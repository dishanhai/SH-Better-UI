// Author: dishanhai
use crate::read_i64;
use std::cmp::Ordering;
use std::slice;

/// Receives the current frame followed by (index, priority, submission frame, sequence).
/// Both long fields are passed low word first. The JVM keeps the callback objects.
#[no_mangle]
pub unsafe extern "C" fn uuk_schedule_order(ptr: *mut i32, len: i32) -> i32 {
    let words = unsafe { slice::from_raw_parts_mut(ptr, len as usize) };
    let frame = read_i64(words[0], words[1]);
    let (jobs, tail) = words[2..].as_chunks_mut::<6>();
    assert!(tail.is_empty());
    jobs.sort_unstable_by_key(|row| {
        let submitted = read_i64(row[2], row[3]);
        let age = frame.wrapping_sub(submitted).wrapping_sub(1).clamp(0, 4) as i32;
        ((row[1] - age).max(0), read_i64(row[4], row[5]))
    });
    jobs.len() as i32
}

/// Rotates among the ordinary phases which have work ready at frame start.
#[no_mangle]
pub extern "C" fn uuk_schedule_reserve(frame: i64, ready: i32, phase_count: i32) -> i32 {
    let start = frame.wrapping_sub(1).rem_euclid(i64::from(phase_count)) as i32;
    (0..phase_count)
        .map(|offset| (start + offset) % phase_count)
        .find(|phase| ready & (1 << phase) != 0)
        .unwrap_or(-1)
}

#[no_mangle]
pub extern "C" fn uuk_schedule_limit(
    phase_cap: i32,
    remaining: i32,
    ordinary: i32,
    reserve_later: i32,
) -> i32 {
    if ordinary == 0 {
        phase_cap
    } else {
        phase_cap.min((remaining - reserve_later).max(0))
    }
}

#[no_mangle]
pub extern "C" fn uuk_schedule_admit(
    used: i32,
    capacity: i32,
    background_used: i32,
    background_capacity: i32,
    worker: i32,
) -> i32 {
    i32::from(used < capacity && (worker == 0 || background_used < background_capacity))
}

// UIDirtyFlag ordinals in the Java 17 API. Compile the seven flags' propagation
// rules into a lookup table once, keeping routine invalidations allocation-free.
const MEASURE: i32 = 1 << 1;
const LAYOUT: i32 = 1 << 2;
const TRANSFORM: i32 = 1 << 3;
const HIT_TEST: i32 = 1 << 4;
const PAINT: i32 = 1 << 5;
const ACCESSIBILITY: i32 = 1 << 6;

#[no_mangle]
pub unsafe extern "C" fn uuk_dirty_plans(ptr: *mut i32, len: i32) -> i32 {
    let plans = unsafe { slice::from_raw_parts_mut(ptr, len as usize) };
    assert_eq!(plans.len(), 1 << 7);
    let upward = MEASURE | PAINT | ACCESSIBILITY;
    for (mask, plan) in plans.iter_mut().enumerate() {
        let mut flags = mask as i32;
        if flags & LAYOUT != 0 {
            flags |= TRANSFORM;
        }
        if flags & TRANSFORM != 0 {
            flags |= HIT_TEST | PAINT;
        }
        *plan = (flags & !upward) | ((flags & upward) << 8);
    }
    len
}

/// Header: flag ordinal and remaining lane quota. Rows: index, depth, generation low/high.
#[no_mangle]
pub unsafe extern "C" fn uuk_dirty_order(ptr: *mut i32, len: i32) -> i32 {
    let words = unsafe { slice::from_raw_parts_mut(ptr, len as usize) };
    let children_first = (1 << words[0]) & (MEASURE | ACCESSIBILITY) != 0;
    let remaining = words[1] as usize;
    let (nodes, tail) = words[2..].as_chunks_mut::<4>();
    assert!(tail.is_empty());
    let compare = |a: &[i32; 4], b: &[i32; 4]| -> Ordering {
        let by_depth = a[1].cmp(&b[1]);
        (if children_first {
            by_depth.reverse()
        } else {
            by_depth
        })
        .then_with(|| read_i64(a[2], a[3]).cmp(&read_i64(b[2], b[3])))
    };
    let limit = nodes.len().min(remaining);
    if limit < nodes.len() {
        nodes.select_nth_unstable_by(limit, compare);
    }
    nodes[..limit].sort_unstable_by(compare);
    limit as i32
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn age_crosses_word_boundary_and_tied_sequences_use_both_words() {
        // Frame 2^32+1. The oldest background job has reached critical priority.
        let mut words = [1, 1, 0, 0, 0, 1, 0, 1, 1, 4, -4, 0, -1, 0, 2, 1, 1, 1, 1, 0];
        unsafe {
            uuk_schedule_order(words.as_mut_ptr(), words.len() as i32);
        }
        assert_eq!([words[2], words[8], words[14]], [1, 0, 2]);
    }

    #[test]
    fn partial_dirty_drain_uses_depth_then_full_generation() {
        let mut words = [
            1, 2, // measure, remaining quota
            0, 2, 1, 1, // child generation 2^32+1
            1, 1, 1, 0, // parent
            2, 2, -1, 0, // child generation 2^32-1
            3, 2, 0, 1, // child generation 2^32
        ];
        let count = unsafe { uuk_dirty_order(words.as_mut_ptr(), words.len() as i32) };
        assert_eq!(count, 2);
        assert_eq!([words[2], words[6]], [2, 3]);
    }
}
