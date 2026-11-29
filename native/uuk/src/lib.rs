// Author: dishanhai
mod access;
mod activity;
mod config;
mod events;
mod graph;
mod handles;
mod lifecycle;
mod metrics;
mod mutation;
mod ownership;
mod registry;
mod schedule;
mod scopes;
mod state;

use std::alloc::{alloc, dealloc, handle_alloc_error, Layout};

fn read_i64(low: i32, high: i32) -> i64 {
    ((high as i64) << 32) | i64::from(low as u32)
}

// ABI shared with RustKernel. All buffers contain little-endian, aligned i32 words.
#[no_mangle]
pub extern "C" fn uuk_abi() -> i32 {
    1
}

#[no_mangle]
pub extern "C" fn uuk_alloc(words: usize) -> *mut i32 {
    let layout = Layout::array::<i32>(words.max(1)).expect("invalid word count");
    let ptr = unsafe { alloc(layout) };
    if ptr.is_null() {
        handle_alloc_error(layout);
    }
    ptr.cast()
}

/// # Safety
/// The caller must pass the pointer and word count from a live uuk_alloc allocation.
#[no_mangle]
pub unsafe extern "C" fn uuk_free(ptr: *mut i32, words: usize) {
    let layout = Layout::array::<i32>(words.max(1)).expect("invalid word count");
    unsafe { dealloc(ptr.cast(), layout) };
}
