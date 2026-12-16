use crate::abi::DIAGNOSTIC_WORDS;
use std::sync::atomic::{AtomicU64, Ordering::Relaxed};

#[derive(Default)]
pub struct Diagnostics {
    pub calls: AtomicU64,
    pub call_nanos: AtomicU64,
    pub copies: AtomicU64,
    pub bytes: AtomicU64,
    pub compute_nanos: AtomicU64,
    pub queue_nanos: AtomicU64,
    pub allocations: AtomicU64,
    pub pool_hits: AtomicU64,
    pub live_bytes: AtomicU64,
    pub peak_bytes: AtomicU64,
    pub live_handles: AtomicU64,
    pub active_tasks: AtomicU64,
    pub workers: AtomicU64,
    pub finished_tasks: AtomicU64,
    latency_buckets: [AtomicU64; 32],
}

impl Diagnostics {
    pub fn allocation(&self, bytes: usize) {
        self.allocations.fetch_add(1, Relaxed);
        let total = self.live_bytes.fetch_add(bytes as u64, Relaxed) + bytes as u64;
        self.peak_bytes.fetch_max(total, Relaxed);
    }

    pub fn copy(&self, bytes: usize) {
        self.copies.fetch_add(1, Relaxed);
        self.bytes.fetch_add(bytes as u64, Relaxed);
    }

    pub fn record_compute_call(&self, nanos: u64, bytes: usize) {
        self.calls.fetch_add(1, Relaxed);
        self.call_nanos.fetch_add(nanos, Relaxed);
        self.compute_nanos.fetch_add(nanos, Relaxed);
        self.bytes.fetch_add(bytes as u64, Relaxed);
        let bucket = nanos.max(1).ilog2().min(31);
        self.latency_buckets[bucket as usize].fetch_add(1, Relaxed);
    }

    pub fn snapshot(&self) -> [u64; DIAGNOSTIC_WORDS as usize] {
        let counters = [
            &self.calls,
            &self.call_nanos,
            &self.copies,
            &self.bytes,
            &self.compute_nanos,
            &self.queue_nanos,
            &self.allocations,
            &self.pool_hits,
            &self.live_bytes,
            &self.peak_bytes,
            &self.live_handles,
            &self.active_tasks,
            &self.workers,
            &self.finished_tasks,
        ]
        .map(|counter| counter.load(Relaxed));
        let mut words = [0; DIAGNOSTIC_WORDS as usize];
        words[..counters.len()].copy_from_slice(&counters);
        let histogram = self
            .latency_buckets
            .each_ref()
            .map(|bucket| bucket.load(Relaxed));
        let samples = histogram.iter().sum::<u64>();
        for (percent, target) in [50, 95, 99].into_iter().zip(&mut words[counters.len()..]) {
            if samples == 0 {
                break;
            }
            let rank = (u128::from(samples) * percent).div_ceil(100) as u64;
            let mut observed = 0;
            for (bucket, count) in histogram.iter().enumerate() {
                observed += count;
                if observed >= rank {
                    *target = if bucket == 31 {
                        i64::MAX as u64
                    } else {
                        (2_u64 << bucket) - 1
                    };
                    break;
                }
            }
        }
        words
    }
}
