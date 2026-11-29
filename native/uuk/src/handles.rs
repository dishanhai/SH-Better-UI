// Author: dishanhai
use std::sync::Mutex;

/// Owns Rust objects referenced by the JVM. Zero is reserved for an absent handle.
/// Lookups are bounds-checked; handles never encode Rust addresses.
pub(crate) struct Handles<T>(Mutex<Vec<Option<T>>>);

impl<T> Handles<T> {
    pub(crate) const fn new() -> Self {
        Self(Mutex::new(Vec::new()))
    }

    pub(crate) fn insert(&self, value: T) -> i32 {
        let mut slots = self.0.lock().unwrap();
        if let Some(index) = slots.iter().position(Option::is_none) {
            slots[index] = Some(value);
            index as i32 + 1
        } else {
            let handle = i32::try_from(slots.len() + 1).expect("UUK handle limit exceeded");
            slots.push(Some(value));
            handle
        }
    }

    pub(crate) fn with<R>(&self, handle: i32, use_value: impl FnOnce(&mut T) -> R) -> Option<R> {
        let index = usize::try_from(handle).ok()?.checked_sub(1)?;
        let mut slots = self.0.lock().unwrap();
        slots.get_mut(index)?.as_mut().map(use_value)
    }

    pub(crate) fn remove(&self, handle: i32) -> bool {
        let mut slots = self.0.lock().unwrap();
        let Some(index) = (handle as usize).checked_sub(1) else {
            return false;
        };
        let removed = slots.get_mut(index).and_then(Option::take).is_some();
        while slots.last().is_some_and(Option::is_none) {
            slots.pop();
        }
        removed
    }
}
