use crate::{Operation, Result, Status, compute, diagnostics::Diagnostics};
use std::{
    panic::{AssertUnwindSafe, catch_unwind},
    sync::{
        Arc, Condvar, Mutex,
        atomic::{AtomicBool, Ordering::Relaxed},
    },
    time::{Duration, Instant},
};

struct Usage {
    tasks: usize,
    bytes: usize,
}

struct Budget {
    usage: Mutex<Usage>,
    tasks: usize,
    bytes: usize,
    stats: Option<Arc<Diagnostics>>,
}

struct Reservation {
    budget: Arc<Budget>,
    bytes: usize,
}

impl Drop for Reservation {
    fn drop(&mut self) {
        let mut usage = self.budget.usage.lock().unwrap();
        usage.tasks -= 1;
        usage.bytes -= self.bytes;
    }
}

struct Job {
    task: Arc<Task>,
    dependency: Option<Arc<Task>>,
    operation: Operation,
    parameter: i32,
    priority: i32,
    input: Vec<u8>,
    queued_at: Option<Instant>,
}

enum State {
    Pending,
    Finished(Result<Vec<u8>>),
}

pub struct Task {
    state: Mutex<State>,
    cancelled: AtomicBool,
    deadline: Option<Instant>,
    reserved: Reservation,
}

impl Task {
    pub fn inspect(&self) -> (Status, usize) {
        match &*self.state.lock().unwrap() {
            State::Pending => (Status::PENDING, 0),
            State::Finished(Ok(bytes)) => (Status::OK, bytes.len()),
            State::Finished(Err(status)) => (*status, 0),
        }
    }

    pub fn cancel(&self) -> Status {
        match &*self.state.lock().unwrap() {
            State::Pending => {
                self.cancelled.store(true, Relaxed);
                Status::OK
            }
            State::Finished(Err(status)) => *status,
            State::Finished(Ok(_)) => Status::OK,
        }
    }

    pub fn read(&self, output: &mut [u8]) -> Result<usize> {
        match &*self.state.lock().unwrap() {
            State::Pending => Err(Status::PENDING),
            State::Finished(Err(error)) => Err(*error),
            State::Finished(Ok(data)) => {
                output
                    .get_mut(..data.len())
                    .ok_or(Status::BUFFER_TOO_SMALL)?
                    .copy_from_slice(data);
                Ok(data.len())
            }
        }
    }

    fn check(&self) -> Result<()> {
        if self.cancelled.load(Relaxed) {
            Err(Status::CANCELLED)
        } else if self
            .deadline
            .is_some_and(|deadline| Instant::now() >= deadline)
        {
            Err(Status::DEADLINE)
        } else {
            Ok(())
        }
    }

    fn finish(&self, result: Result<Vec<u8>>) {
        let mut state = self.state.lock().unwrap();
        *state = State::Finished(self.check().and(result));
    }
}

#[derive(Default)]
struct Queue {
    jobs: Vec<Job>,
    workers: usize,
}

struct Completion {
    epoch: Mutex<u64>,
    changed: Condvar,
}

impl Completion {
    fn signal(&self) {
        let mut epoch = self.epoch.lock().unwrap();
        *epoch = epoch.wrapping_add(1).max(1);
        self.changed.notify_all();
    }
}

pub struct Scheduler {
    pool: rayon::ThreadPool,
    queue: Arc<Mutex<Queue>>,
    budget: Arc<Budget>,
    completion: Arc<Completion>,
}

#[derive(Default)]
pub struct Options {
    pub parameter: i32,
    pub priority: i32,
    pub timeout: Option<Duration>,
    pub dependency: Option<Arc<Task>>,
}

impl Scheduler {
    pub fn new(
        threads: usize,
        max_tasks: usize,
        max_bytes: usize,
        stats: Option<Arc<Diagnostics>>,
    ) -> Result<Self> {
        if !(1..=256).contains(&threads) || max_tasks == 0 || max_bytes == 0 {
            return Err(Status::INVALID_ARGUMENT);
        }
        let pool = rayon::ThreadPoolBuilder::new()
            .num_threads(threads)
            .thread_name(|index| format!("rnec-{index}"))
            .build()
            .map_err(|_| Status::ALLOCATION)?;
        Ok(Self {
            pool,
            queue: Arc::default(),
            completion: Arc::new(Completion {
                epoch: Mutex::new(1),
                changed: Condvar::new(),
            }),
            budget: Arc::new(Budget {
                usage: Mutex::new(Usage { tasks: 0, bytes: 0 }),
                tasks: max_tasks,
                bytes: max_bytes,
                stats,
            }),
        })
    }

    pub fn pool(&self) -> &rayon::ThreadPool {
        &self.pool
    }

    /// Returns the current completion generation, or waits for it to differ from the given one.
    pub fn wait_for_completion(&self, observed: u64, timeout: Duration) -> u64 {
        let epoch = self.completion.epoch.lock().unwrap();
        if *epoch != observed || timeout.is_zero() {
            return *epoch;
        }
        *self
            .completion
            .changed
            .wait_timeout_while(epoch, timeout, |epoch| *epoch == observed)
            .unwrap()
            .0
    }

    pub fn wake_waiters(&self) {
        self.completion.signal();
    }

    pub fn submit(
        &self,
        operation: Operation,
        input: &[u8],
        options: Options,
    ) -> Result<Arc<Task>> {
        let output_bytes = operation.output_bytes(input.len())?;
        let bytes = input
            .len()
            .checked_add(output_bytes)
            .ok_or(Status::INVALID_ARGUMENT)?;
        if options
            .dependency
            .as_ref()
            .is_some_and(|task| !Arc::ptr_eq(&task.reserved.budget, &self.budget))
        {
            return Err(Status::INVALID_HANDLE);
        }
        let deadline = options
            .timeout
            .map(|timeout| {
                Instant::now()
                    .checked_add(timeout)
                    .ok_or(Status::INVALID_ARGUMENT)
            })
            .transpose()?;
        let mut usage = self.budget.usage.lock().unwrap();
        if usage.tasks >= self.budget.tasks || bytes > self.budget.bytes - usage.bytes {
            return Err(Status::BACKPRESSURE);
        }
        usage.tasks += 1;
        usage.bytes += bytes;
        drop(usage);
        let reserved = Reservation {
            budget: self.budget.clone(),
            bytes,
        };
        let mut snapshot = Vec::new();
        snapshot
            .try_reserve_exact(input.len())
            .map_err(|_| Status::ALLOCATION)?;
        snapshot.extend_from_slice(input);
        let task = Arc::new(Task {
            state: Mutex::new(State::Pending),
            cancelled: AtomicBool::new(false),
            deadline,
            reserved,
        });
        let stats = self.budget.stats.clone();
        if let Some(stats) = &stats {
            stats.active_tasks.fetch_add(1, Relaxed);
            stats.copy(input.len());
        }
        let mut queue = self.queue.lock().unwrap();
        let job = Job {
            task: task.clone(),
            dependency: options.dependency,
            operation,
            parameter: options.parameter,
            priority: options.priority,
            input: snapshot,
            queued_at: stats.as_ref().map(|_| Instant::now()),
        };
        let position = queue
            .jobs
            .partition_point(|old| old.priority >= job.priority);
        queue.jobs.insert(position, job);
        if queue.workers < self.pool.current_num_threads() {
            queue.workers += 1;
            let queue = self.queue.clone();
            let completion = self.completion.clone();
            self.pool
                .spawn(move || drain(&queue, &completion, stats.as_deref()));
        }
        Ok(task)
    }
}

fn drain(queue: &Mutex<Queue>, completion: &Completion, stats: Option<&Diagnostics>) {
    if let Some(stats) = stats {
        stats.workers.fetch_add(1, Relaxed);
    }
    loop {
        let job = {
            let mut queue = queue.lock().unwrap();
            let ready = queue.jobs.iter().position(|job| {
                job.task.check().is_err()
                    || job
                        .dependency
                        .as_ref()
                        .is_none_or(|dep| dep.inspect().0 != Status::PENDING)
            });
            let Some(index) = ready else {
                queue.workers -= 1;
                break;
            };
            queue.jobs.remove(index)
        };
        let start = stats.map(|_| Instant::now());
        let result = catch_unwind(AssertUnwindSafe(|| {
            job.task.check()?;
            if job
                .dependency
                .as_ref()
                .is_some_and(|dep| dep.inspect().0 != Status::OK)
            {
                return Err(Status::DEPENDENCY);
            }
            let size = job.operation.output_bytes(job.input.len())?;
            let mut output = Vec::new();
            output
                .try_reserve_exact(size)
                .map_err(|_| Status::ALLOCATION)?;
            output.resize(size, 0);
            compute::execute_on_worker(
                job.operation,
                &job.input,
                &mut output,
                job.parameter,
                || job.task.check(),
            )?;
            Ok(output)
        }))
        .unwrap_or(Err(Status::PANIC));
        if let (Some(stats), Some(start), Some(queued)) = (stats, start, job.queued_at) {
            stats
                .queue_nanos
                .fetch_add(start.duration_since(queued).as_nanos() as u64, Relaxed);
            stats
                .compute_nanos
                .fetch_add(start.elapsed().as_nanos() as u64, Relaxed);
            stats.finished_tasks.fetch_add(1, Relaxed);
            stats.active_tasks.fetch_sub(1, Relaxed);
        }
        job.task.finish(result);
        drop(job);
        completion.signal();
    }
    if let Some(stats) = stats {
        stats.workers.fetch_sub(1, Relaxed);
    }
}
