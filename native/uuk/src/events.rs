// Author: dishanhai
use std::slice;

const STOPPED: i32 = 1;
const IMMEDIATE: i32 = 2;
const PREVENTED: i32 = 4;
const HANDLED: i32 = 8;
const CONSUMED: i32 = 16;

// Compiled once per classloader. The host can apply listener decisions within
// the callback, even for nested dispatch, without crossing into Wasm each time.
#[no_mangle]
pub unsafe extern "C" fn uuk_event_actions(ptr: *mut i32, len: i32) -> i32 {
    let actions = unsafe { slice::from_raw_parts_mut(ptr, len as usize) };
    actions.copy_from_slice(&[
        STOPPED,
        STOPPED | IMMEDIATE,
        0,
        PREVENTED,
        HANDLED,
        STOPPED | IMMEDIATE | CONSUMED,
    ]);
    len
}

/// Encode each hop as (target-first path index << 2) | UIEventPhase ordinal.
#[no_mangle]
pub unsafe extern "C" fn uuk_event_route(ptr: *mut i32, len: i32) -> i32 {
    let hops = unsafe { slice::from_raw_parts_mut(ptr, len as usize) };
    let ancestors = len / 2;
    for (slot, hop) in hops.iter_mut().enumerate() {
        let position = slot as i32;
        *hop = match position.cmp(&ancestors) {
            std::cmp::Ordering::Less => (ancestors - position) << 2,
            std::cmp::Ordering::Equal => 1, // TARGET at path[0]
            std::cmp::Ordering::Greater => ((position - ancestors) << 2) | 2,
        };
    }
    len
}
