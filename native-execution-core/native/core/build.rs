#[path = "../../tools/bindgen/src/generator.rs"]
mod generator;

fn main() {
    generator::build("core");
}
