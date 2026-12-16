#![no_main]

use libfuzzer_sys::fuzz_target;
use rnec_core::{codec, command, structure::Structure};

fuzz_target!(|bytes: &[u8]| {
    let mut workspace = [0_u8; 256];
    let _ = command::execute(bytes, &mut workspace, None);
    let _ = Structure::from_binary(bytes);
    let _ = Structure::from_json(bytes);
    let _ = codec::read_varint(&mut &bytes[..]);
    let _ = codec::decompress_lz4(bytes, &mut workspace);
});
