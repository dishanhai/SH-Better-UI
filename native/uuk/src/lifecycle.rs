// Author: dishanhai
// Each bit indexes the corresponding Java 17 API enum. RustKernelContractTest pins this ABI.
mod engine {
    pub const NEW: u32 = 0;
    pub const DISCOVERING: u32 = 1;
    pub const REGISTERING: u32 = 2;
    pub const RESOLVING: u32 = 3;
    pub const INITIALIZING: u32 = 4;
    pub const READY: u32 = 5;
    pub const RUNNING: u32 = 6;
    pub const STOPPING: u32 = 7;
    pub const TERMINATED: u32 = 8;
    pub const FAILED: u32 = 9;
}

#[no_mangle]
pub extern "C" fn engine_transitions(state: u32) -> u32 {
    use engine::*;
    match state {
        NEW => (1 << DISCOVERING) | (1 << STOPPING),
        DISCOVERING => (1 << REGISTERING) | (1 << FAILED),
        REGISTERING => (1 << RESOLVING) | (1 << FAILED),
        RESOLVING => (1 << INITIALIZING) | (1 << FAILED),
        INITIALIZING => (1 << READY) | (1 << FAILED),
        READY => (1 << RUNNING) | (1 << FAILED),
        RUNNING => (1 << STOPPING) | (1 << FAILED),
        FAILED => 1 << STOPPING,
        STOPPING => 1 << TERMINATED,
        _ => 0,
    }
}

mod module {
    pub const DISCOVERED: u32 = 0;
    pub const REGISTERING: u32 = 1;
    pub const REGISTERED: u32 = 2;
    pub const STARTING: u32 = 3;
    pub const RUNNING: u32 = 4;
    pub const STOPPING: u32 = 5;
    pub const TERMINATED: u32 = 6;
    pub const FAILED: u32 = 7;
    pub const BLOCKED: u32 = 8;
}

#[no_mangle]
pub extern "C" fn module_transitions(state: u32) -> u32 {
    use module::*;
    match state {
        DISCOVERED => (1 << REGISTERING) | (1 << BLOCKED),
        REGISTERING => (1 << REGISTERED) | (1 << FAILED),
        REGISTERED => (1 << STARTING) | (1 << BLOCKED) | (1 << TERMINATED),
        STARTING => (1 << RUNNING) | (1 << STOPPING),
        RUNNING => 1 << STOPPING,
        STOPPING => (1 << TERMINATED) | (1 << FAILED),
        _ => 0,
    }
}

pub(crate) mod scope {
    pub const ENGINE: u32 = 0;
    pub const MODULE: u32 = 1;
    pub const CLIENT_SESSION: u32 = 2;
    pub const SCREEN: u32 = 3;
    pub const UI_TREE: u32 = 4;
    pub const COMPONENT: u32 = 5;
    pub const RESOURCE_RELOAD: u32 = 6;
    pub const SERVER_SESSION: u32 = 7;
}

#[no_mangle]
pub extern "C" fn scope_children(parent: u32) -> u32 {
    use scope::*;
    match parent {
        ENGINE | MODULE => {
            (1 << CLIENT_SESSION) | (1 << SCREEN) | (1 << RESOURCE_RELOAD) | (1 << SERVER_SESSION)
        }
        CLIENT_SESSION => (1 << SCREEN) | (1 << UI_TREE),
        SCREEN => 1 << UI_TREE,
        UI_TREE | COMPONENT => 1 << COMPONENT,
        _ => 0,
    }
}
