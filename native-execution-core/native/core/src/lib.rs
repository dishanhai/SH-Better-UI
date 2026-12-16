//! Platform-independent execution, memory and protocol implementation.

pub mod abi {
    include!(concat!(env!("OUT_DIR"), "/generated.rs"));
}
pub mod codec;
pub mod command;
pub mod compute;
pub mod diagnostics;
pub mod handle;
pub mod memory;
pub mod scheduler;
pub mod spatial;
pub mod structure;

pub use abi::{Operation, Status};
pub type Result<T> = std::result::Result<T, Status>;
