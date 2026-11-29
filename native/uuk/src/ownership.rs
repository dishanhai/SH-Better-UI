// Author: dishanhai
// ConflictPolicy ordinals; pin their correspondence in the host ABI test.
const REJECT: u32 = 0;
const REPLACE: u32 = 1;
const QUEUE: u32 = 2;
const RETARGET: u32 = 4;
const COEXIST: u32 = 5;

#[no_mangle]
pub extern "C" fn resource_policies(kind: u32) -> u32 {
    const ANIMATION_PROPERTY: u32 = 2;
    const MODAL_LAYER: u32 = 4;
    const EVENT_SUBSCRIPTION: u32 = 7;
    let exclusive = (1 << REJECT) | (1 << REPLACE);
    match kind {
        ANIMATION_PROPERTY => exclusive | (1 << QUEUE) | (1 << RETARGET),
        MODAL_LAYER | EVENT_SUBSCRIPTION => exclusive | (1 << COEXIST),
        _ => exclusive,
    }
}

// Admission result: activate, replace, queue or renew. Negative results describe the refusal.
// Permissions and callback-bearing leases live in the host.
#[no_mangle]
pub extern "C" fn lease_admit(
    policy: u32,
    active: u32,
    waiting: u32,
    held_priority: i32,
    priority: i32,
    same_owner: bool,
    same_target: bool,
    all_shared: bool,
) -> i32 {
    if active == 0 {
        return 0;
    }
    let can_replace = priority > held_priority || (same_owner && priority == held_priority);
    match policy {
        REPLACE if active == 1 && can_replace => 1,
        REPLACE => -1,
        QUEUE if waiting < 16 => 2,
        QUEUE => -2,
        RETARGET if same_owner && same_target && can_replace => 3,
        RETARGET => -3,
        COEXIST if active < 64 && all_shared => 0,
        COEXIST => -4,
        _ => -5,
    }
}
