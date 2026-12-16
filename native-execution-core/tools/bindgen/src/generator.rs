#![allow(dead_code)]

use std::{fs, path::Path};

const PACKAGE: &str = "com.dishanhai.rnec";

struct Operation<'a> {
    name: &'a str,
    id: &'a str,
    input: &'a str,
    output: &'a str,
    description: &'a str,
}

struct Method<'a> {
    name: &'a str,
    result: &'a str,
    args: Vec<(&'a str, &'a str)>,
}

#[derive(Default)]
struct Schema<'a> {
    constants: Vec<(&'a str, &'a str)>,
    statuses: Vec<(&'a str, &'a str)>,
    operations: Vec<Operation<'a>>,
    methods: Vec<Method<'a>>,
    fingerprint: u64,
}

fn parse(source: &str) -> Schema<'_> {
    let mut schema = Schema {
        fingerprint: 0xcbf29ce484222325,
        ..Schema::default()
    };
    let mut ids = std::collections::HashSet::new();
    for line in source
        .lines()
        .map(str::trim)
        .filter(|line| !line.is_empty() && !line.starts_with('#'))
    {
        let (fields, description) = line.split_once('"').unwrap_or((line, ""));
        let tokens: Vec<_> = fields.split_whitespace().collect();
        for byte in tokens.join(" ").bytes().chain(*b"\n") {
            schema.fingerprint = (schema.fingerprint ^ u64::from(byte)).wrapping_mul(0x100000001b3);
        }
        match tokens.as_slice() {
            [kind @ ("const" | "status"), name, value] => {
                value.parse::<u32>().expect("invalid u32");
                let target = if *kind == "const" {
                    &mut schema.constants
                } else {
                    &mut schema.statuses
                };
                assert!(
                    !target.iter().any(|(old, _)| old == name),
                    "duplicate constant {name}"
                );
                target.push((name, value));
            }
            ["operation", name, id, input, output] => {
                assert!(
                    ids.insert(id.parse::<u32>().expect("invalid operation ID")),
                    "duplicate ID {id}"
                );
                assert!(
                    !schema.operations.iter().any(|op| op.name == *name),
                    "duplicate operation {name}"
                );
                input.parse::<usize>().expect("invalid input stride");
                output.parse::<usize>().expect("invalid output stride");
                schema.operations.push(Operation {
                    name,
                    id,
                    input,
                    output,
                    description: description.trim_end_matches('"'),
                });
            }
            ["native", name, result, params @ ..] => {
                assert!(
                    !schema.methods.iter().any(|method| method.name == *name),
                    "duplicate method {name}"
                );
                assert!(matches!(*result, "int" | "long"), "invalid return type");
                let args = params
                    .iter()
                    .map(|param| {
                        let (kind, name) = param.split_once(':').expect("missing argument name");
                        types(kind);
                        (kind, name)
                    })
                    .collect();
                schema.methods.push(Method { name, result, args });
            }
            _ => panic!("invalid IDL line {line}"),
        }
    }
    schema
}

fn types(kind: &str) -> (&'static str, &'static str, &'static str) {
    match kind {
        "int" => ("int", "jint", "I"),
        "long" => ("long", "jlong", "J"),
        "buffer" => ("java.nio.ByteBuffer", "jobject", "Ljava/nio/ByteBuffer;"),
        "array" => ("byte[]", "jbyteArray", "[B"),
        _ => panic!("unknown JNI type {kind}"),
    }
}

fn enum_name(name: &str) -> String {
    let mut result = String::new();
    for (index, ch) in name.chars().enumerate() {
        if index > 0 && ch.is_ascii_uppercase() {
            result.push('_');
        }
        result.push(ch.to_ascii_uppercase());
    }
    result
}

fn snake_case(name: &str) -> String {
    enum_name(name).to_ascii_lowercase()
}

fn lower_first(name: &str) -> String {
    name[..1].to_ascii_lowercase() + &name[1..]
}

fn core(schema: &Schema) -> String {
    let mut out = String::new();
    for &(name, value) in &schema.constants {
        out += &format!("pub const {name}: u32 = {value};\n");
    }
    out += &format!("pub const FINGERPRINT: u64 = {};\n", schema.fingerprint);
    out += "#[allow(non_camel_case_types)]\n#[derive(Clone, Copy, Debug, PartialEq, Eq)]\n#[repr(i32)]\npub enum Status {\n";
    for &(name, value) in &schema.statuses {
        out += &format!("{name} = {value},\n");
    }
    out += "}\n#[derive(Clone, Copy, Debug, PartialEq, Eq)]\n#[repr(u32)]\npub enum Operation {\n";
    for op in &schema.operations {
        out += &format!("{} = {},\n", op.name, op.id);
    }
    out += "}\nimpl TryFrom<u32> for Operation {\n type Error = Status;\n fn try_from(value: u32) -> Result<Self, Status> { match value {\n";
    for op in &schema.operations {
        out += &format!("{} => Ok(Self::{}),\n", op.id, op.name);
    }
    out += "_ => Err(Status::UNSUPPORTED), } } }\nimpl Operation {\npub fn strides(self) -> (usize, usize) { match self {\n";
    for op in &schema.operations {
        out += &format!("Self::{} => ({}, {}),\n", op.name, op.input, op.output);
    }
    out + "} } }\n"
}

fn jni(schema: &Schema) -> String {
    let mut out = String::new();
    let mut registrations = String::new();
    for method in &schema.methods {
        let (_, result, result_desc) = types(method.result);
        let mut params = String::from("env: *mut JNIEnv, _: jclass");
        let mut args = String::from("env");
        let mut signature = String::from("(");
        for &(kind, name) in &method.args {
            let (_, rust, desc) = types(kind);
            let name = snake_case(name);
            params += &format!(", {name}: {rust}");
            args += &format!(", {name}");
            signature += desc;
        }
        let name = snake_case(method.name);
        let fallback = if matches!(name.as_str(), "encode_structure" | "decompress_lz4") {
            "-(Status::PANIC as jint)"
        } else if method.result == "int" {
            "Status::PANIC as jint"
        } else if matches!(name.as_str(), "execute_batch" | "inspect") {
            "Status::PANIC as jlong"
        } else {
            "0"
        };
        let call = if method
            .args
            .iter()
            .any(|&(kind, _)| matches!(kind, "buffer" | "array"))
        {
            format!("unsafe {{ {name}({args}) }}")
        } else {
            format!("{name}({args})")
        };
        out += &format!(
            "unsafe extern \"system\" fn jni_{name}({params}) -> {result} {{\n    boundary({fallback}, || {call})\n}}\n"
        );
        registrations += &format!(
            "JNINativeMethod {{ name: c\"{}\".as_ptr().cast_mut(), signature: c\"{signature}){result_desc}\".as_ptr().cast_mut(), fnPtr: jni_{name} as *mut std::ffi::c_void }},\n",
            method.name
        );
    }
    out + &format!(
        "fn methods() -> [JNINativeMethod; {}] {{ [{registrations}] }}\n",
        schema.methods.len()
    )
}

fn java(schema: &Schema, output: &Path) {
    let prefix = format!("// Generated from rnec.idl.\npackage {PACKAGE};\n\n");
    let mut abi = prefix.clone() + "public final class Abi {\n    private Abi() {}\n";
    for &(name, value) in &schema.constants {
        abi += &format!("    public static final int {name} = {value};\n");
    }
    abi += &format!(
        "    public static final long FINGERPRINT = 0x{:016x}L;\n}}\n",
        schema.fingerprint
    );
    write(&output.join("Abi.java"), &abi);
    let mut statuses = prefix.clone() + "public final class Status {\n    private Status() {}\n";
    for &(name, value) in &schema.statuses {
        statuses += &format!("    public static final int {name} = {value};\n");
    }
    statuses += "    public static String name(int code) {\n        return switch (code) {\n";
    for &(name, _) in &schema.statuses {
        statuses += &format!("            case {name} -> \"{name}\";\n");
    }
    statuses += "            default -> \"UNKNOWN(\" + code + \")\";\n        };\n    }\n}\n";
    write(&output.join("Status.java"), &statuses);
    let mut ops = prefix.clone() + "public enum Operation {\n";
    let variants = schema
        .operations
        .iter()
        .map(|op| {
            format!(
                "    {}({}, {}, {})",
                enum_name(op.name),
                op.id,
                op.input,
                op.output
            )
        })
        .collect::<Vec<_>>()
        .join(",\n");
    ops += &variants;
    ops += ";\n\n    public final int id;\n    public final int inputStride;\n    public final int outputStride;\n\n    Operation(int id, int inputStride, int outputStride) {\n        this.id = id;\n        this.inputStride = inputStride;\n        this.outputStride = outputStride;\n    }\n\n    public int outputBytes(int inputBytes) {\n        if (inputBytes < 0 || inputBytes % inputStride != 0) throw new IllegalArgumentException(\"inputBytes\");\n        return switch (this) {\n            case HASH64 -> Long.BYTES;\n            case COMPRESS_LZ4 -> Math.toIntExact((long) inputBytes * Abi.LZ4_WORST_PER_100 / 100 + Abi.LZ4_WORST_OVERHEAD + Abi.LZ4_HEADER_BYTES);\n            default -> Math.multiplyExact(inputBytes / inputStride, outputStride);\n        };\n    }\n}\n";
    write(&output.join("Operation.java"), &ops);
    let mut typed = prefix.clone()
        + "public final class NativeOperations {\n    private NativeOperations() {}\n";
    for op in &schema.operations {
        let name = lower_first(op.name);
        let op = enum_name(op.name);
        typed += &format!(
            "\n    public static int {name}(NativeContext context, DirectBuffer data, int input, int inputBytes, int output, int parameter) {{\n        Operation operation = Operation.{op};\n        return context.execute(operation, data, input, inputBytes, output, operation.outputBytes(inputBytes), parameter);\n    }}\n"
        );
    }
    typed += "}\n";
    write(&output.join("NativeOperations.java"), &typed);
    let mut bindings = prefix + "final class NativeBindings {\n    private NativeBindings() {}\n";
    for method in &schema.methods {
        let args = method
            .args
            .iter()
            .map(|&(kind, name)| format!("{} {name}", types(kind).0))
            .collect::<Vec<_>>()
            .join(", ");
        bindings += &format!(
            "    static native {} {}({args});\n",
            method.result, method.name
        );
    }
    bindings += "}\n";
    write(&output.join("NativeBindings.java"), &bindings);
}

fn kotlin(schema: &Schema, output: &Path) {
    let mut out = format!("// Generated from rnec.idl.\npackage {PACKAGE}\n\n");
    for op in &schema.operations {
        let name = lower_first(op.name);
        let operation = enum_name(op.name);
        out += &format!(
            "fun BatchDsl.{name}(input: Span, output: Span, parameter: Int = 0, after: Command? = null, parallel: Boolean = false): Command =\n    command(Operation.{operation}, input, output, parameter, after, parallel)\n\n"
        );
        out += &format!(
            "fun NativeRuntime.{name}(data: DirectBuffer, input: Span, outputOffset: Int, parameter: Int = 0): Int =\n    NativeOperations.{name}(context, data, input.offset, input.bytes, outputOffset, parameter)\n\n"
        );
    }
    write(&output.join("Operations.kt"), &out);
}

fn docs(schema: &Schema) -> String {
    let mut out = format!(
        "# IDL 生成表\n\nABI 指纹 `{:016x}`。\n\n| 运算 | ID | 输入步长 | 输出步长 | 记录 |\n| --- | ---: | ---: | ---: | --- |\n",
        schema.fingerprint
    );
    for op in &schema.operations {
        out += &format!(
            "| `{}` | {} | {} | {} | {} |\n",
            op.name, op.id, op.input, op.output, op.description
        );
    }
    out += "\n| ABI 常量 | 数值 |\n| --- | ---: |\n";
    for &(name, value) in schema.constants.iter().chain(&schema.statuses) {
        out += &format!("| `{name}` | {value} |\n");
    }
    out
}

fn write(path: &Path, contents: &str) {
    if fs::read_to_string(path).as_deref().ok() != Some(contents) {
        fs::create_dir_all(path.parent().expect("parent")).expect("create generation directory");
        fs::write(path, contents).expect("write generated binding");
    }
}

pub fn build(kind: &str) {
    let spec = Path::new("../../abi/rnec.idl");
    let source = fs::read_to_string(spec).expect("read IDL");
    let schema = parse(&source);
    let generated = match kind {
        "core" => core(&schema),
        "jni" => jni(&schema),
        _ => unreachable!(),
    };
    let out = std::env::var_os("OUT_DIR").expect("OUT_DIR");
    write(&Path::new(&out).join("generated.rs"), &generated);
    println!("cargo:rerun-if-changed={}", spec.display());
    println!("cargo:rerun-if-changed=../../tools/bindgen/src/generator.rs");
}

pub fn generate(spec: &Path, output: &Path) {
    let source = fs::read_to_string(spec).expect("read IDL");
    let schema = parse(&source);
    java(&schema, &output.join("java/com/dishanhai/rnec"));
    kotlin(&schema, &output.join("kotlin/com/dishanhai/rnec"));
    write(&output.join("ABI_TABLE.md"), &docs(&schema));
}
