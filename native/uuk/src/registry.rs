// Author: dishanhai
use std::cmp::{Ordering, Reverse};

/// # Safety
/// The caller supplies an aligned, writable allocation of `len` words.
#[no_mangle]
pub unsafe extern "C" fn registry_order_offers(ptr: *mut i32, len: i32) -> i32 {
    if ptr.is_null()
        || len < 0
        || len % 7 != 0
        || len as usize > isize::MAX as usize / size_of::<i32>()
    {
        return -1;
    }
    let words = unsafe { std::slice::from_raw_parts_mut(ptr, len as usize) };
    let count = words.len() / 7;
    let mut order: Vec<usize> = (0..count).collect();
    order.sort_by_key(|&index| {
        let offer = &words[index * 7..][..7];
        // key, primary before fallback, higher priority and version, provider.
        (
            offer[0],
            offer[1],
            Reverse(offer[2]),
            Reverse((offer[3], offer[4], offer[5])),
            offer[6],
        )
    });
    for (word, index) in words.iter_mut().zip(order) {
        *word = index as i32;
    }
    count as i32
}

// Each bit describes an audience: 0 external, 1 owner, 2 kernel, 3 kernel owner.
#[no_mangle]
pub extern "C" fn registry_visibility(visibility: i32) -> i32 {
    match visibility {
        0 => 0b1111, // PUBLIC
        1 => 0b1010, // MODULE_PRIVATE
        2 => 0b1100, // KERNEL_PRIVATE
        _ => 0,
    }
}

#[no_mangle]
pub extern "C" fn registry_replace(
    policy: i32,
    previous_visibility: i32,
    next_visibility: i32,
    owner_order: i32,
    previous_replaceable: i32,
    next_replaceable: i32,
    previous_priority: i32,
    next_priority: i32,
    version_order: i32,
) -> i32 {
    match policy {
        0 => return 2, // REJECT
        1 => return 0, // KEEP_EXISTING
        2 | 3 => (),   // REPLACE_IF_ALLOWED / SELECT_BY_PRIORITY
        _ => return -1,
    }
    if previous_visibility != next_visibility || (previous_visibility == 1 && owner_order != 0) {
        return 3;
    }
    if previous_replaceable == 0 || (policy == 3 && next_replaceable == 0) {
        return 4;
    }
    let preferred = next_priority
        .cmp(&previous_priority)
        .then(version_order.cmp(&0))
        .then(0.cmp(&owner_order));
    i32::from(policy == 2 || preferred == Ordering::Greater)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn stable_capability_order_accepts_full_signed_priorities() {
        let mut words = [
            2,
            0,
            99,
            0,
            0,
            0,
            0,
            1,
            0,
            i32::MIN,
            0,
            0,
            0,
            0,
            1,
            1,
            i32::MAX,
            1,
            0,
            0,
            0,
            1,
            0,
            i32::MAX,
            1,
            0,
            0,
            0,
            1,
            0,
            i32::MAX,
            1,
            0,
            0,
            0,
        ];
        assert_eq!(
            unsafe { registry_order_offers(words.as_mut_ptr(), words.len() as i32) },
            5
        );
        assert_eq!(&words[..5], &[3, 4, 1, 2, 0]);
    }

    #[test]
    fn private_replacement_preserves_ownership_before_priority() {
        assert_eq!(registry_replace(3, 1, 1, -1, 1, 1, 0, 1, 0), 3);
        assert_eq!(registry_replace(3, 0, 0, -1, 1, 1, 0, 0, 0), 1);
        assert_eq!(registry_replace(3, 0, 0, 0, 1, 1, 0, 0, 0), 0);
        assert_eq!(registry_replace(3, 0, 0, 0, 1, 0, 0, 0, 0), 4);
        assert_eq!(registry_replace(2, 0, 0, 0, 1, 0, 0, 0, 0), 1);
    }
}
