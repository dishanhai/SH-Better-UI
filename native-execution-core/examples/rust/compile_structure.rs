use rnec_core::structure::Structure;

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let args: Vec<_> = std::env::args_os().collect();
    let [_, input, output] = args.as_slice() else {
        return Err("usage: compile-structure <source.json> <output.bin>".into());
    };
    let structure = Structure::from_json(&std::fs::read(input)?)
        .map_err(|error| format!("compile structure: {error:?}"))?;
    let mut bytes = vec![0; structure.binary_bytes()];
    structure
        .encode(&mut bytes)
        .map_err(|error| format!("encode structure: {error:?}"))?;
    std::fs::write(output, bytes)?;
    Ok(())
}
