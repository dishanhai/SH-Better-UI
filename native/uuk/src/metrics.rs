// Author: dishanhai
use crate::read_i64;
use std::slice;

/// Six output words precede the nonempty snapshot of 64-bit sample durations.
/// Sampling stays in the host so the disabled path and timing boundaries are unchanged.
#[no_mangle]
pub unsafe extern "C" fn uuk_metrics_percentiles(ptr: *mut i32, len: i32) -> i32 {
    let words = unsafe { slice::from_raw_parts_mut(ptr, len as usize) };
    let (output, samples) = words.split_at_mut(6);
    let (samples, tail) = samples.as_chunks_mut::<2>();
    assert!(tail.is_empty() && !samples.is_empty());
    samples.sort_unstable_by_key(|value| read_i64(value[0], value[1]));
    for (slot, percentile) in output.as_chunks_mut::<2>().0.iter_mut().zip([50, 95, 99]) {
        let index = (samples.len() * percentile).div_ceil(100) - 1;
        slot.copy_from_slice(&samples[index]);
    }
    3
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn snapshot_percentiles_use_nearest_rank_and_full_width() {
        let mut words = vec![0; 6];
        for sample in (0..100).rev() {
            words.extend([sample, 17]); // all observations exceed 32 bits
        }
        unsafe {
            uuk_metrics_percentiles(words.as_mut_ptr(), words.len() as i32);
        }
        assert_eq!(words[..6], [49, 17, 94, 17, 98, 17]);
    }
}
