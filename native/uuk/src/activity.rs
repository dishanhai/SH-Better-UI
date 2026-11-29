// Author: dishanhai
use crate::read_i64;
use std::{cmp::Reverse, slice};

const MIN_DWELL: i64 = 600_000_000;
const FAIRNESS_INTERVAL: i64 = 500_000_000;
const FAIRNESS_POINT: i64 = 5_000_000;
const CRITICAL: i32 = 4;
const NOTIFICATION: i32 = 1;

#[no_mangle]
pub extern "C" fn uuk_activity_dwell() -> i64 {
    MIN_DWELL
}

#[no_mangle]
pub extern "C" fn uuk_activity_interval() -> i64 {
    FAIRNESS_INTERVAL
}

/// Header: primary, primarySince, pinned, now (each low/high) and interacting.
/// Rows: index, instance, priority, kind, waitingSince, updatedAt and interruptible.
#[no_mangle]
pub unsafe extern "C" fn uuk_activity_rank(ptr: *mut i32, len: i32) -> i32 {
    let words = unsafe { slice::from_raw_parts_mut(ptr, len as usize) };
    let primary = read_i64(words[0], words[1]);
    let primary_since = read_i64(words[2], words[3]);
    let pinned = read_i64(words[4], words[5]);
    let now = read_i64(words[6], words[7]);
    let interacting = words[8] != 0;
    let (rows, tail) = words[9..].as_chunks_mut::<10>();
    assert!(tail.is_empty());
    rows.sort_unstable_by_key(|row| {
        let id = read_i64(row[1], row[2]);
        let wait_nanos = now.wrapping_sub(read_i64(row[5], row[6]));
        let waiting = if id == primary {
            0
        } else {
            (wait_nanos.max(0) / FAIRNESS_POINT).min(6_000)
        };
        let fresh = now.wrapping_sub(read_i64(row[7], row[8])) < FAIRNESS_INTERVAL;
        let score = i64::from(row[3]) * 1_000
            + waiting
            + 80 * i64::from(fresh)
            + 150 * i64::from(row[4] == NOTIFICATION)
            + 8_000 * i64::from(id == pinned)
            + 16_000 * i64::from(row[3] == CRITICAL);
        (Reverse(score), id, row[0])
    });
    if let Some(index) = rows
        .iter()
        .enumerate()
        .skip(1)
        .find(|(_, row)| read_i64(row[1], row[2]) == primary)
        .map(|(i, _)| i)
    {
        let keep_primary = interacting
            || rows[0][3] != CRITICAL
                && (rows[index][9] == 0 || now.wrapping_sub(primary_since) < MIN_DWELL);
        if keep_primary {
            rows[..=index].rotate_right(1);
        }
    }
    rows.len() as i32
}
