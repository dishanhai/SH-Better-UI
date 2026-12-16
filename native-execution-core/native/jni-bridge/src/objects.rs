use rnec_core::{
    Result, Status,
    diagnostics::Diagnostics,
    handle::Registry,
    memory::{Buffer, Pool},
    scheduler::{Scheduler, Task},
    structure::Structure,
};
use std::{
    collections::HashMap,
    sync::{Arc, Mutex, OnceLock, atomic::Ordering::Relaxed},
};

pub enum Resource {
    Buffer(Mutex<Buffer>),
    Structure(Structure),
    Task(Arc<Task>),
}

pub enum Entry {
    Context(Context),
    Child { owner: u64, resource: Resource },
}

#[derive(Default)]
struct Children {
    handles: HashMap<u64, usize>,
    structures: usize,
}

pub struct Context {
    children: Mutex<Option<Children>>,
    pub scheduler: Scheduler,
    pub memory: Arc<Pool>,
    pub stats: Option<Arc<Diagnostics>>,
    pub max_bytes: usize,
}

impl Context {
    pub fn open(
        threads: usize,
        max_tasks: usize,
        max_bytes: usize,
        diagnostics: bool,
    ) -> Result<u64> {
        let stats = diagnostics.then(|| Arc::new(Diagnostics::default()));
        let scheduler = Scheduler::new(threads, max_tasks, max_bytes, stats.clone())?;
        let memory = Pool::new(max_bytes, stats.clone());
        let context = Self {
            children: Mutex::new(Some(Children::default())),
            scheduler,
            memory,
            stats,
            max_bytes,
        };
        registry()
            .insert(Entry::Context(context))
            .ok_or(Status::ALLOCATION)
    }

    pub fn insert(&self, owner: u64, resource: impl FnOnce() -> Result<Resource>) -> Result<u64> {
        let mut children = self.children.lock().unwrap();
        let children = children.as_mut().ok_or(Status::CLOSED)?;
        let entry = resource()?;
        let bytes = match &entry {
            Resource::Structure(structure) => structure.storage_bytes(),
            _ => 0,
        };
        if bytes > self.max_bytes - children.structures {
            return Err(Status::BACKPRESSURE);
        }
        if let Some(handle) = registry().insert(Entry::Child {
            owner,
            resource: entry,
        }) {
            children.structures += bytes;
            children.handles.insert(handle, bytes);
            if let Some(stats) = &self.stats {
                stats.live_handles.fetch_add(1, Relaxed);
            }
            return Ok(handle);
        }
        Err(Status::ALLOCATION)
    }

    fn release(&self, owner: u64, handle: u64) -> Result<()> {
        let mut children = self.children.lock().unwrap();
        let state = children.as_mut().ok_or(Status::CLOSED)?;
        let bytes = state
            .handles
            .remove(&handle)
            .ok_or(Status::INVALID_HANDLE)?;
        state.structures -= bytes;
        remove_child(owner, handle);
        if let Some(stats) = &self.stats {
            stats.live_handles.fetch_sub(1, Relaxed);
        }
        Ok(())
    }

    fn close(&self, owner: u64) {
        if let Some(state) = self.children.lock().unwrap().take() {
            for handle in state.handles.into_keys() {
                remove_child(owner, handle);
            }
            if let Some(stats) = &self.stats {
                stats.live_handles.store(0, Relaxed);
            }
        }
        self.scheduler.wake_waiters();
    }
}

fn remove_child(owner: u64, handle: u64) {
    let entry = registry().remove(
        handle,
        |entry| matches!(entry, Entry::Child { owner: actual, .. } if *actual == owner),
    );
    if let Some(Entry::Child {
        resource: Resource::Task(task),
        ..
    }) = entry.as_deref()
    {
        task.cancel();
    }
}

impl Entry {
    pub fn context(&self) -> Result<&Context> {
        match self {
            Self::Context(context) => Ok(context),
            _ => Err(Status::INVALID_HANDLE),
        }
    }

    pub fn resource(&self, context: u64) -> Result<&Resource> {
        match self {
            Self::Child { owner, resource } if *owner == context => Ok(resource),
            _ => Err(Status::INVALID_HANDLE),
        }
    }
}

impl Resource {
    pub fn task(&self) -> Result<&Arc<Task>> {
        match self {
            Self::Task(task) => Ok(task),
            _ => Err(Status::INVALID_HANDLE),
        }
    }

    pub fn structure(&self) -> Result<&Structure> {
        match self {
            Self::Structure(structure) => Ok(structure),
            _ => Err(Status::INVALID_HANDLE),
        }
    }

    pub fn buffer(&self) -> Result<&Mutex<Buffer>> {
        match self {
            Self::Buffer(buffer) => Ok(buffer),
            _ => Err(Status::INVALID_HANDLE),
        }
    }
}

fn registry() -> &'static Registry<Entry> {
    static REGISTRY: OnceLock<Registry<Entry>> = OnceLock::new();
    REGISTRY.get_or_init(Registry::default)
}

pub fn get(handle: u64) -> Result<Arc<Entry>> {
    registry().get(handle).ok_or(Status::INVALID_HANDLE)
}

pub fn release(owner: u64, handle: u64) -> Result<()> {
    if owner == handle {
        let entry = registry()
            .remove(handle, |entry| matches!(entry, Entry::Context(_)))
            .ok_or(Status::INVALID_HANDLE)?;
        entry.context()?.close(owner);
        Ok(())
    } else {
        get(owner)?.context()?.release(owner, handle)
    }
}
