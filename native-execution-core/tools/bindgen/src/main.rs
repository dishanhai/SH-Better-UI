mod generator;

fn main() {
    let args: Vec<_> = std::env::args_os().collect();
    assert_eq!(
        args.len(),
        3,
        "usage: rnec-bindgen <idl> <output-directory>"
    );
    generator::generate(args[1].as_ref(), args[2].as_ref());
}
