use std::array;
use std::sync::{
    Arc, RwLock,
    atomic::{AtomicUsize, Ordering},
};

const SHARDS: usize = 32;

struct Slot<T> {
    generation: u32,
    value: Option<Arc<T>>,
}

struct Shard<T> {
    slots: Vec<Slot<T>>,
    free: Vec<usize>,
}

pub struct Registry<T> {
    shards: [RwLock<Shard<T>>; SHARDS],
    next: AtomicUsize,
}

impl<T> Default for Registry<T> {
    fn default() -> Self {
        Self {
            shards: array::from_fn(|_| {
                RwLock::new(Shard {
                    slots: Vec::new(),
                    free: Vec::new(),
                })
            }),
            next: AtomicUsize::new(0),
        }
    }
}

impl<T> Registry<T> {
    pub fn insert(&self, value: T) -> Option<u64> {
        let index = self.next.fetch_add(1, Ordering::Relaxed) % SHARDS;
        let mut shard = self.shards[index].write().unwrap();
        let local = if let Some(local) = shard.free.pop() {
            local
        } else {
            let local = shard.slots.len();
            u32::try_from(local.checked_mul(SHARDS)?.checked_add(index)?).ok()?;
            shard.slots.push(Slot {
                generation: 1,
                value: None,
            });
            local
        };
        let slot = &mut shard.slots[local];
        slot.value = Some(Arc::new(value));
        Some((u64::from(slot.generation) << 32) | (local * SHARDS + index) as u64)
    }

    pub fn get(&self, handle: u64) -> Option<Arc<T>> {
        let (shard, local, generation) = self.decode(handle);
        let shard = shard.read().unwrap();
        let slot = shard.slots.get(local)?;
        (slot.generation == generation)
            .then_some(slot.value.as_ref()?)
            .cloned()
    }

    pub fn remove(&self, handle: u64, can_remove: impl FnOnce(&T) -> bool) -> Option<Arc<T>> {
        let (shard, local, generation) = self.decode(handle);
        let mut shard = shard.write().unwrap();
        let slot = shard.slots.get_mut(local)?;
        if slot.generation != generation || !can_remove(slot.value.as_ref()?) {
            return None;
        }
        let value = slot.value.take();
        if let Some(next) = slot.generation.checked_add(1) {
            slot.generation = next;
            shard.free.push(local);
        }
        // A generation that reaches u32::MAX retires the slot.
        value
    }

    fn decode(&self, handle: u64) -> (&RwLock<Shard<T>>, usize, u32) {
        let key = handle as u32 as usize;
        (
            &self.shards[key % SHARDS],
            key / SHARDS,
            (handle >> 32) as u32,
        )
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reuse_and_overflow_retire_old_handles() {
        let registry = Registry::default();
        let first = registry.insert(1).unwrap();
        let reference = registry.get(first).unwrap();
        assert!(registry.remove(first, |_| false).is_none());
        assert_eq!(*registry.remove(first, |_| true).unwrap(), 1);
        assert_eq!(*reference, 1);
        assert!(registry.get(first).is_none());
        registry.next.store(0, Ordering::Relaxed);
        let next = registry.insert(2).unwrap();
        assert_eq!(next as u32, first as u32);
        assert_ne!(next, first);
        registry.shards[0].write().unwrap().slots[0].generation = u32::MAX;
        assert!(
            registry
                .remove(u64::from(u32::MAX) << 32, |_| true)
                .is_some()
        );
        registry.next.store(0, Ordering::Relaxed);
        assert_ne!(registry.insert(3).unwrap() as u32, first as u32);
    }
}
