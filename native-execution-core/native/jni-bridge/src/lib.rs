#![allow(clippy::too_many_arguments)]

use jni_sys::*;
use rnec_core::{
    Operation, Result, Status, abi::*, codec, command, compute, diagnostics::Diagnostics,
    scheduler::Options, structure::Structure,
};
use std::{
    cell::Cell,
    ops::Range,
    panic::{AssertUnwindSafe, catch_unwind},
    ptr::NonNull,
    sync::Mutex,
    time::{Duration, Instant},
};

mod objects;
use objects::{Context, Resource};

include!(concat!(env!("OUT_DIR"), "/generated.rs"));

thread_local! {
    static LAST_STATUS: Cell<Status> = const { Cell::new(Status::OK) };
}

fn boundary<T>(fallback: T, operation: impl FnOnce() -> T) -> T {
    catch_unwind(AssertUnwindSafe(operation)).unwrap_or_else(|_| {
        LAST_STATUS.set(Status::PANIC);
        fallback
    })
}

/// # Safety
/// The JVM supplies a valid JavaVM and invokes this during library loading.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn JNI_OnLoad(vm: *mut JavaVM, _: *mut std::ffi::c_void) -> jint {
    boundary(JNI_ERR, || {
        let mut environment = std::ptr::null_mut();
        // SAFETY: JVM guarantees a live VM table on this thread during JNI_OnLoad.
        unsafe {
            if ((**vm).GetEnv.unwrap())(vm, &mut environment, JNI_VERSION_1_8) != JNI_OK {
                return JNI_ERR;
            }
            let env: *mut JNIEnv = environment.cast();
            let class =
                ((**env).FindClass.unwrap())(env, c"com/dishanhai/rnec/NativeBindings".as_ptr());
            if class.is_null() {
                return JNI_ERR;
            }
            let methods = methods();
            let result = ((**env).RegisterNatives.unwrap())(
                env,
                class,
                methods.as_ptr(),
                methods.len() as jint,
            );
            ((**env).DeleteLocalRef.unwrap())(env, class);
            if result == JNI_OK {
                JNI_VERSION_1_8
            } else {
                JNI_ERR
            }
        }
    })
}

fn status(result: Result<()>) -> jint {
    result.err().unwrap_or(Status::OK) as jint
}

fn handle(result: Result<u64>) -> jlong {
    match result {
        Ok(value) => value as jlong,
        Err(error) => {
            LAST_STATUS.set(error);
            0
        }
    }
}

fn pack(high: u32, low: Status) -> jlong {
    ((u64::from(high) << 32) | low as u64) as jlong
}

fn integer(value: jint) -> Result<usize> {
    usize::try_from(value).map_err(|_| Status::INVALID_ARGUMENT)
}

fn range(start: jint, length: jint) -> Result<Range<usize>> {
    let start = integer(start)?;
    Ok(start..start + integer(length)?)
}

struct Region {
    ptr: NonNull<u8>,
    len: usize,
}

impl Region {
    unsafe fn get(env: *mut JNIEnv, buffer: jobject) -> Result<Self> {
        if buffer.is_null() {
            return Err(Status::INVALID_ARGUMENT);
        }
        // SAFETY: env and the local buffer reference are supplied by this JNI invocation.
        let (capacity, ptr) = unsafe {
            (
                ((**env).GetDirectBufferCapacity.unwrap())(env, buffer),
                ((**env).GetDirectBufferAddress.unwrap())(env, buffer),
            )
        };
        let len = usize::try_from(capacity)
            .ok()
            .filter(|&size| size <= jint::MAX as usize)
            .ok_or(Status::INVALID_ARGUMENT)?;
        let ptr = if len == 0 {
            NonNull::dangling()
        } else {
            NonNull::new(ptr.cast()).ok_or(Status::INVALID_ARGUMENT)?
        };
        Ok(Self { ptr, len })
    }

    fn overlaps(&self, other: &Self) -> bool {
        let (a, b) = (self.ptr.as_ptr() as usize, other.ptr.as_ptr() as usize);
        self.len != 0
            && other.len != 0
            && a < b.saturating_add(other.len)
            && b < a.saturating_add(self.len)
    }

    unsafe fn bytes(&self) -> &[u8] {
        // SAFETY: callers keep the JNI object live and guarantee no writer during this borrow.
        unsafe { std::slice::from_raw_parts(self.ptr.as_ptr(), self.len) }
    }

    unsafe fn bytes_mut(&mut self) -> &mut [u8] {
        // SAFETY: callers keep the initialized, writable JNI object live and guarantee exclusive access.
        unsafe { std::slice::from_raw_parts_mut(self.ptr.as_ptr(), self.len) }
    }
}

// Only package-private NativeBindings can call these functions. Its callers exclusively hold the
// NativeBuffer monitor or use privately allocated buffers scoped to the calling thread.
fn abi_version(_: *mut JNIEnv) -> jint {
    ABI_VERSION as jint
}
fn fingerprint(_: *mut JNIEnv) -> jlong {
    FINGERPRINT as jlong
}
fn capabilities(_: *mut JNIEnv) -> jlong {
    (CAP_DIRECT | CAP_COMMANDS | CAP_TASKS | CAP_STRUCTURE | CAP_PARALLEL | CAP_MEMORY) as jlong
}
fn backend(_: *mut JNIEnv) -> jint {
    compute::backend() as jint
}
fn noop(_: *mut JNIEnv) -> jint {
    Status::OK as jint
}
fn add(_: *mut JNIEnv, a: jint, b: jint) -> jint {
    a.wrapping_add(b)
}
fn last_status(_: *mut JNIEnv) -> jint {
    LAST_STATUS.replace(Status::OK) as jint
}
fn open_context(
    _: *mut JNIEnv,
    threads: jint,
    max_tasks: jint,
    max_bytes: jint,
    diagnostics: jint,
) -> jlong {
    handle((|| {
        Context::open(
            integer(threads)?,
            integer(max_tasks)?,
            integer(max_bytes)?,
            diagnostics != 0,
        )
    })())
}
fn release(_: *mut JNIEnv, context: jlong, handle: jlong) -> jint {
    status(objects::release(context as u64, handle as u64))
}

fn measured<T>(stats: Option<&Diagnostics>, bytes: usize, work: impl FnOnce() -> T) -> T {
    let Some(stats) = stats else { return work() };
    let start = Instant::now();
    let result = work();
    stats.record_compute_call(start.elapsed().as_nanos() as u64, bytes);
    result
}

unsafe fn execute(
    env: *mut JNIEnv,
    context: jlong,
    operation: jint,
    data: jobject,
    input: jint,
    input_length: jint,
    output: jint,
    output_length: jint,
    parameter: jint,
) -> jint {
    status((|| {
        let entry = objects::get(context as u64)?;
        let context = entry.context()?;
        // SAFETY: the Java NativeBuffer monitor protects this private direct allocation.
        let mut region = unsafe { Region::get(env, data)? };
        let (input, output) = compute::split_io(
            unsafe { region.bytes_mut() },
            range(input, input_length)?,
            range(output, output_length)?,
        )?;
        let op = Operation::try_from(operation as u32)?;
        measured(
            context.stats.as_deref(),
            input.len() + op.output_bytes(input.len())?,
            || compute::execute(op, input, output, parameter),
        )
    })())
}

unsafe fn execute_batch(
    env: *mut JNIEnv,
    context: jlong,
    program: jobject,
    data: jobject,
) -> jlong {
    let launch = || -> Result<_> {
        let entry = objects::get(context as u64)?;
        let context = entry.context()?;
        // SAFETY: the program is owned and frozen by Batch; the data monitor prevents concurrent access.
        let (program, mut data) = unsafe { (Region::get(env, program)?, Region::get(env, data)?) };
        if program.overlaps(&data) {
            return Err(Status::INVALID_ARGUMENT);
        }
        let program = unsafe { program.bytes() };
        let data = unsafe { data.bytes_mut() };
        Ok(measured(context.stats.as_deref(), program.len(), || {
            command::execute(program, data, Some(context.scheduler.pool()))
        }))
    };
    match launch() {
        Ok(Ok(())) => pack(0, Status::OK),
        Ok(Err(error)) => pack(error.index.map_or(0, |index| index + 1), error.status),
        Err(error) => pack(0, error),
    }
}

fn allocate(_: *mut JNIEnv, context: jlong, size: jint, alignment: jint) -> jlong {
    handle((|| {
        let entry = objects::get(context as u64)?;
        let owner = entry.context()?;
        owner.insert(context as u64, || {
            Ok(Resource::Buffer(Mutex::new(
                owner.memory.acquire(integer(size)?, integer(alignment)?)?,
            )))
        })
    })())
}

unsafe fn transfer(
    env: *mut JNIEnv,
    context: jlong,
    handle: jlong,
    data: jobject,
    offset: jint,
    length: jint,
    write: jint,
) -> jint {
    status((|| {
        let entry = objects::get(context as u64)?;
        let owner = entry.context()?;
        let entry = objects::get(handle as u64)?;
        let mut buffer = entry.resource(context as u64)?.buffer()?.lock().unwrap();
        let length = integer(length)?;
        let target = buffer
            .bytes()
            .get_mut(range(offset, length as jint)?)
            .ok_or(Status::INVALID_ARGUMENT)?;
        // SAFETY: data is exclusive while its owning JVM buffer monitor is held.
        let mut region = unsafe { Region::get(env, data)? };
        let source = unsafe { region.bytes_mut() }
            .get_mut(..length)
            .ok_or(Status::BUFFER_TOO_SMALL)?;
        if write == 0 {
            source.copy_from_slice(target);
        } else {
            target.copy_from_slice(source);
        }
        if let Some(stats) = &owner.stats {
            stats.copy(length);
        }
        Ok(())
    })())
}

fn run_native(
    _: *mut JNIEnv,
    context: jlong,
    handle: jlong,
    operation: jint,
    input: jint,
    input_length: jint,
    output: jint,
    output_length: jint,
    parameter: jint,
) -> jint {
    status((|| {
        let entry = objects::get(context as u64)?;
        let owner = entry.context()?;
        let entry = objects::get(handle as u64)?;
        let mut buffer = entry.resource(context as u64)?.buffer()?.lock().unwrap();
        let (input, output) = compute::split_io(
            buffer.bytes(),
            range(input, input_length)?,
            range(output, output_length)?,
        )?;
        let op = Operation::try_from(operation as u32)?;
        measured(
            owner.stats.as_deref(),
            input.len() + op.output_bytes(input.len())?,
            || compute::execute(op, input, output, parameter),
        )
    })())
}

unsafe fn load_structure(
    env: *mut JNIEnv,
    context: jlong,
    data: jobject,
    length: jint,
    json: jint,
) -> jlong {
    handle((|| {
        let entry = objects::get(context as u64)?;
        let owner = entry.context()?;
        let length = integer(length)?;
        if length > owner.max_bytes {
            return Err(Status::BACKPRESSURE);
        }
        // SAFETY: synchronous read of the private source allocation guarded by Java.
        let region = unsafe { Region::get(env, data)? };
        let bytes = unsafe { region.bytes() }
            .get(..length)
            .ok_or(Status::BUFFER_TOO_SMALL)?;
        owner.insert(context as u64, || {
            Ok(Resource::Structure(if json == 0 {
                Structure::from_binary(bytes)?
            } else {
                Structure::from_json(bytes)?
            }))
        })
    })())
}

unsafe fn match_structure(
    env: *mut JNIEnv,
    context: jlong,
    structure: jlong,
    data: jobject,
    input: jint,
    input_length: jint,
    output: jint,
    output_length: jint,
) -> jint {
    status((|| {
        let owner = objects::get(context as u64)?;
        let owner = owner.context()?;
        let entry = objects::get(structure as u64)?;
        let structure = entry.resource(context as u64)?.structure()?;
        // SAFETY: the Java data buffer is exclusively locked through this call.
        let mut region = unsafe { Region::get(env, data)? };
        let (input, output) = compute::split_io(
            unsafe { region.bytes_mut() },
            range(input, input_length)?,
            range(output, output_length)?,
        )?;
        measured(
            owner.stats.as_deref(),
            input.len() + STRUCTURE_RESULT_BYTES as usize,
            || structure.match_snapshot(input, output, Some(owner.scheduler.pool())),
        )
    })())
}

unsafe fn encode_structure(
    env: *mut JNIEnv,
    context: jlong,
    structure: jlong,
    data: jobject,
) -> jint {
    (|| -> Result<usize> {
        objects::get(context as u64)?.context()?;
        let entry = objects::get(structure as u64)?;
        let structure = entry.resource(context as u64)?.structure()?;
        // SAFETY: the Java data buffer is exclusively locked through this call.
        let mut region = unsafe { Region::get(env, data)? };
        structure.encode(unsafe { region.bytes_mut() })
    })()
    .map_or_else(|error| -(error as jint), |size| size as jint)
}

unsafe fn decompress_lz4(
    env: *mut JNIEnv,
    context: jlong,
    data: jobject,
    input: jint,
    input_length: jint,
    output: jint,
    output_length: jint,
) -> jint {
    (|| -> Result<usize> {
        let owner = objects::get(context as u64)?;
        let owner = owner.context()?;
        // SAFETY: Java holds the private buffer monitor for this JNI call.
        let mut region = unsafe { Region::get(env, data)? };
        let (input, output) = compute::split_io(
            unsafe { region.bytes_mut() },
            range(input, input_length)?,
            range(output, output_length)?,
        )?;
        measured(owner.stats.as_deref(), input.len() + output.len(), || {
            codec::decompress_lz4_buffer(input, output)
        })
    })()
    .map_or_else(|error| -(error as jint), |size| size as jint)
}

unsafe fn submit(
    env: *mut JNIEnv,
    context: jlong,
    operation: jint,
    data: jobject,
    offset: jint,
    length: jint,
    parameter: jint,
    priority: jint,
    timeout_nanos: jlong,
    dependency: jlong,
) -> jlong {
    handle((|| {
        let entry = objects::get(context as u64)?;
        let owner = entry.context()?;
        let operation = Operation::try_from(operation as u32)?;
        let timeout = match timeout_nanos {
            -1 => None,
            nanos => Some(Duration::from_nanos(
                u64::try_from(nanos).map_err(|_| Status::INVALID_ARGUMENT)?,
            )),
        };
        let dependency = if dependency == 0 {
            None
        } else {
            Some(
                objects::get(dependency as u64)?
                    .resource(context as u64)?
                    .task()?
                    .clone(),
            )
        };
        // SAFETY: the buffer monitor excludes writers and submit copies before returning.
        let region = unsafe { Region::get(env, data)? };
        let source = unsafe { region.bytes() }
            .get(range(offset, length)?)
            .ok_or(Status::INVALID_ARGUMENT)?;
        owner.insert(context as u64, || {
            Ok(Resource::Task(owner.scheduler.submit(
                operation,
                source,
                Options {
                    parameter,
                    priority,
                    timeout,
                    dependency,
                },
            )?))
        })
    })())
}

fn inspect(_: *mut JNIEnv, context: jlong, task: jlong) -> jlong {
    let result = objects::get(task as u64)
        .and_then(|entry| Ok(entry.resource(context as u64)?.task()?.inspect()));
    match result {
        Ok((state, bytes)) => pack(bytes as u32, state),
        Err(error) => pack(0, error),
    }
}

fn wait_for_completion(
    _: *mut JNIEnv,
    context: jlong,
    observed: jlong,
    timeout_nanos: jlong,
) -> jlong {
    handle((|| {
        let entry = objects::get(context as u64)?;
        let owner = entry.context()?;
        let timeout = u64::try_from(timeout_nanos).map_err(|_| Status::INVALID_ARGUMENT)?;
        Ok(owner
            .scheduler
            .wait_for_completion(observed as u64, Duration::from_nanos(timeout)))
    })())
}

unsafe fn poll_tasks(env: *mut JNIEnv, context: jlong, records: jobject, count: jint) -> jint {
    status((|| {
        objects::get(context as u64)?.context()?;
        let count = integer(count)?;
        // SAFETY: result records use a private thread-confined direct buffer.
        let mut region = unsafe { Region::get(env, records)? };
        let bytes = unsafe { region.bytes_mut() }
            .get_mut(
                ..count
                    .checked_mul(POLL_RECORD_BYTES as usize)
                    .ok_or(Status::INVALID_ARGUMENT)?,
            )
            .ok_or(Status::BUFFER_TOO_SMALL)?;
        for row in bytes.as_chunks_mut::<{ POLL_RECORD_BYTES as usize }>().0 {
            let offset = POLL_HANDLE_OFFSET as usize;
            let task = i64::from_le_bytes(row[offset..offset + 8].try_into().unwrap());
            let packed = inspect(env, context, task);
            let status = POLL_STATUS_OFFSET as usize;
            let length = POLL_LENGTH_OFFSET as usize;
            row[status..status + 4].copy_from_slice(&(packed as i32).to_le_bytes());
            row[length..length + 4].copy_from_slice(&((packed >> 32) as i32).to_le_bytes());
        }
        Ok(())
    })())
}

unsafe fn read_task(env: *mut JNIEnv, context: jlong, task: jlong, data: jobject) -> jint {
    status((|| {
        let owner = objects::get(context as u64)?;
        let owner = owner.context()?;
        let entry = objects::get(task as u64)?;
        let task = entry.resource(context as u64)?.task()?;
        // SAFETY: the result buffer is private to the collector or locked by the caller.
        let mut region = unsafe { Region::get(env, data)? };
        let size = task.read(unsafe { region.bytes_mut() })?;
        if let Some(stats) = &owner.stats {
            stats.copy(size);
        }
        Ok(())
    })())
}

fn cancel(_: *mut JNIEnv, context: jlong, task: jlong) -> jint {
    objects::get(task as u64)
        .and_then(|entry| Ok(entry.resource(context as u64)?.task()?.cancel()))
        .unwrap_or_else(|error| error) as jint
}

unsafe fn diagnostics(env: *mut JNIEnv, context: jlong, data: jobject) -> jint {
    status((|| {
        let entry = objects::get(context as u64)?;
        let owner = entry.context()?;
        let snapshot = owner.stats.as_ref().ok_or(Status::UNSUPPORTED)?.snapshot();
        // SAFETY: the diagnostics result buffer is a local direct allocation.
        let mut region = unsafe { Region::get(env, data)? };
        let output = unsafe { region.bytes_mut() }
            .get_mut(..snapshot.len() * 8)
            .ok_or(Status::BUFFER_TOO_SMALL)?;
        for (word, row) in snapshot.into_iter().zip(output.as_chunks_mut::<8>().0) {
            *row = word.to_le_bytes();
        }
        Ok(())
    })())
}

unsafe fn execute_array(
    env: *mut JNIEnv,
    operation: jint,
    input: jbyteArray,
    output: jbyteArray,
    parameter: jint,
) -> jint {
    status((|| {
        if input.is_null() || output.is_null() {
            return Err(Status::INVALID_ARGUMENT);
        }
        let op = Operation::try_from(operation as u32)?;
        // SAFETY: JNI owns both valid local array references; no array is pinned.
        let table = unsafe { &**env };
        let (size, capacity) = unsafe {
            (
                table.GetArrayLength.unwrap()(env, input),
                table.GetArrayLength.unwrap()(env, output),
            )
        };
        let result_bytes = op.output_bytes(integer(size)?)?;
        if result_bytes > integer(capacity)? {
            return Err(Status::BUFFER_TOO_SMALL);
        }
        let mut snapshot = vec![0_u8; size as usize];
        let mut result = vec![0_u8; result_bytes];
        unsafe {
            table.GetByteArrayRegion.unwrap()(env, input, 0, size, snapshot.as_mut_ptr().cast())
        };
        if unsafe { table.ExceptionCheck.unwrap()(env) } != 0 {
            return Err(Status::INVALID_ARGUMENT);
        }
        compute::execute(op, &snapshot, &mut result, parameter)?;
        unsafe {
            table.SetByteArrayRegion.unwrap()(
                env,
                output,
                0,
                result_bytes as jint,
                result.as_ptr().cast(),
            )
        };
        Ok(())
    })())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn panic_becomes_a_status_and_same_thread_can_resume() {
        assert_eq!(
            boundary(Status::PANIC as jint, || panic!("test panic")),
            Status::PANIC as jint
        );
        assert_eq!(last_status(std::ptr::null_mut()), Status::PANIC as jint);
        assert_eq!(boundary(-1, || add(std::ptr::null_mut(), 7, 11)), 18);
        assert_eq!(last_status(std::ptr::null_mut()), Status::OK as jint);
    }
}
