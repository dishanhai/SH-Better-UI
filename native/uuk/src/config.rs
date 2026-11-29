// Author: dishanhai
use crate::lifecycle::scope::{COMPONENT, SCREEN};

// Create a lookup plan for an immutable scope ancestry. Input: number of scopes
// followed by their kinds, from target to root. Output: (depth << 3) | ConfigLayer.
#[no_mangle]
pub unsafe extern "C" fn config_lookup(ptr: *mut i32, len: i32) -> i32 {
    let words = unsafe { std::slice::from_raw_parts_mut(ptr, len as usize) };
    let count = words[0] as usize;
    let kinds = words[1..=count].to_vec();
    let mut written = 0;
    let mut push = |depth: usize, layer| {
        words[written] = ((depth as i32) << 3) | layer;
        written += 1;
    };
    for depth in 0..count {
        push(depth, 6);
    } // Runtime overrides
    for (kind, layer) in [(COMPONENT, 5), (SCREEN, 4)] {
        for (depth, &candidate) in kinds.iter().enumerate() {
            if candidate == kind as i32 {
                push(depth, layer);
            }
        }
    }
    for layer in [3, 2, 1] {
        push(count - 1, layer);
    } // User, theme, module defaults
    written as i32
}
