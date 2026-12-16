use crate::{Result, Status, diagnostics::Diagnostics};
use std::{
    alloc::{Layout, alloc_zeroed, dealloc},
    ptr::NonNull,
    sync::{Arc, Mutex, atomic::Ordering::Relaxed},
};

struct Allocation {
    ptr: NonNull<u8>,
    layout: Layout,
    stats: Option<Arc<Diagnostics>>,
}

// SAFETY: Allocation owns this allocation exclusively. Its mutable view requires &mut.
unsafe impl Send for Allocation {}

impl Allocation {
    fn new(layout: Layout, stats: Option<Arc<Diagnostics>>) -> Result<Self> {
        // SAFETY: layout has a nonzero size.
        let ptr = NonNull::new(unsafe { alloc_zeroed(layout) }).ok_or(Status::ALLOCATION)?;
        if let Some(stats) = &stats {
            stats.allocation(layout.size());
        }
        Ok(Self { ptr, layout, stats })
    }

    fn bytes(&mut self) -> &mut [u8] {
        // SAFETY: memory is initialized and owned for the lifetime of the exclusive borrow.
        unsafe { std::slice::from_raw_parts_mut(self.ptr.as_ptr(), self.layout.size()) }
    }
}

impl Drop for Allocation {
    fn drop(&mut self) {
        // SAFETY: sole owner of memory allocated with exactly this layout.
        unsafe { dealloc(self.ptr.as_ptr(), self.layout) };
        if let Some(stats) = &self.stats {
            stats
                .live_bytes
                .fetch_sub(self.layout.size() as u64, Relaxed);
        }
    }
}

struct PoolState {
    cached: Vec<Allocation>,
    reserved: usize,
}

pub struct Pool {
    state: Mutex<PoolState>,
    limit: usize,
    stats: Option<Arc<Diagnostics>>,
}

impl Pool {
    pub fn new(byte_limit: usize, stats: Option<Arc<Diagnostics>>) -> Arc<Self> {
        Arc::new(Self {
            state: Mutex::new(PoolState {
                cached: Vec::new(),
                reserved: 0,
            }),
            limit: byte_limit,
            stats,
        })
    }

    pub fn acquire(self: &Arc<Self>, bytes: usize, alignment: usize) -> Result<Buffer> {
        if alignment > 4096 {
            return Err(Status::INVALID_ARGUMENT);
        }
        let layout = Layout::from_size_align(bytes.max(1), alignment)
            .map_err(|_| Status::INVALID_ARGUMENT)?;
        let mut state = self.state.lock().unwrap();
        let allocation =
            if let Some(index) = state.cached.iter().position(|entry| entry.layout == layout) {
                if let Some(stats) = &self.stats {
                    stats.pool_hits.fetch_add(1, Relaxed);
                }
                state.cached.swap_remove(index)
            } else {
                while layout.size() > self.limit - state.reserved {
                    let entry = state.cached.pop().ok_or(Status::BACKPRESSURE)?;
                    state.reserved -= entry.layout.size();
                }
                let entry = Allocation::new(layout, self.stats.clone())?;
                state.reserved += layout.size();
                entry
            };
        Ok(Buffer {
            allocation: Some(allocation),
            pool: self.clone(),
            length: bytes,
        })
    }
}

pub struct Buffer {
    allocation: Option<Allocation>,
    pool: Arc<Pool>,
    length: usize,
}

impl Buffer {
    pub fn bytes(&mut self) -> &mut [u8] {
        &mut self.allocation.as_mut().unwrap().bytes()[..self.length]
    }
}

impl Drop for Buffer {
    fn drop(&mut self) {
        let mut allocation = self.allocation.take().unwrap();
        allocation.bytes().fill(0);
        let mut state = self.pool.state.lock().unwrap();
        if state.cached.len() < 16 {
            state.cached.push(allocation);
        } else {
            state.reserved -= allocation.layout.size();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn alignment_budget_and_zeroed_reuse() {
        let stats = Arc::new(Diagnostics::default());
        let pool = Pool::new(128, Some(stats.clone()));
        let mut first = pool.acquire(100, 64).unwrap();
        let bytes = first.bytes();
        assert_eq!(bytes.as_ptr() as usize % 64, 0);
        bytes.fill(255);
        assert!(matches!(pool.acquire(29, 64), Err(Status::BACKPRESSURE)));
        drop(first);
        assert_eq!(pool.acquire(100, 64).unwrap().bytes(), [0; 100]);
        assert_eq!(stats.pool_hits.load(Relaxed), 1);
        assert!(pool.acquire(128, 8).is_ok());
    }
}
