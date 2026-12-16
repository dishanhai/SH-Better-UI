import java.security.MessageDigest
import java.util.Locale

plugins {
    base
    kotlin("jvm") version "2.2.21" apply false
}

allprojects {
    group = "com.dishanhai.rnec"
    version = "0.1.0"
}

val cargo = providers.gradleProperty("cargo").orElse(providers.environmentVariable("CARGO")).orElse("cargo")
val sources = files("Cargo.toml", "Cargo.lock", "abi", "tools/bindgen", "native/core", "native/jni-bridge")
val generated = layout.buildDirectory.dir("generated/bindings")
val releaseDir = layout.projectDirectory.dir("target/release")
val os = System.getProperty("os.name").lowercase(Locale.ROOT)
val platformOs = when {
    os.startsWith("windows") -> "windows"
    os.startsWith("linux") -> "linux"
    os.startsWith("mac") -> "macos"
    else -> error("Unsupported RNEC build OS: $os")
}
val arch = when (val architecture = System.getProperty("os.arch").lowercase(Locale.ROOT)) {
    "amd64", "x86_64" -> "x86_64"
    "arm64", "aarch64" -> "aarch64"
    else -> error("Unsupported RNEC build architecture: $architecture")
}
val platform = "$platformOs-$arch"
val library = when (platformOs) {
    "windows" -> "rnec.dll"
    "macos" -> "librnec.dylib"
    else -> "librnec.so"
}
val staged = layout.buildDirectory.dir("native-resources")
val provided = providers.gradleProperty("nativeLibrary")

val generateBindings by tasks.registering(Exec::class) {
    inputs.files("Cargo.toml", "Cargo.lock", "abi/rnec.idl", "tools/bindgen")
    inputs.property("cargo", cargo)
    outputs.dir(generated)
    commandLine(cargo.get(), "run", "--locked", "-q", "-p", "rnec-bindgen", "--", "abi/rnec.idl", generated.get().asFile.absolutePath)
}

val buildNative by tasks.registering(Exec::class) {
    inputs.files(sources)
    inputs.property("cargo", cargo)
    outputs.file(releaseDir.file(library))
    // Cargo fingerprints its toolchain and configuration and handles incremental rebuilds.
    outputs.upToDateWhen { false }
    environment("CARGO_TARGET_DIR", layout.projectDirectory.dir("target").asFile)
    commandLine(cargo.get(), "build", "--locked", "--release", "-p", "rnec-jni")
}

val testNative by tasks.registering(Exec::class) {
    commandLine(cargo.get(), "test", "--locked", "--workspace")
}

val stageNative by tasks.registering {
    if (!provided.isPresent) dependsOn(buildNative)
    val source = provided.map { file(it) }.orElse(releaseDir.file(library).asFile)
    inputs.file(source)
    inputs.property("platform", platform)
    outputs.dir(staged)
    doLast {
        val destination = staged.get().dir("META-INF/rnec/$platform").asFile
        destination.mkdirs()
        val binary = destination.resolve(library)
        source.get().copyTo(binary, overwrite = true)
        val digest = MessageDigest.getInstance("SHA-256")
        binary.inputStream().use { stream ->
            val bytes = ByteArray(65_536)
            while (true) {
                val count = stream.read(bytes)
                if (count < 0) break
                digest.update(bytes, 0, count)
            }
        }
        destination.resolve("$library.sha256").writeText(java.util.HexFormat.of().formatHex(digest.digest()) + "\n")
    }
}

tasks.named("check") { dependsOn(testNative, ":java-api:check", ":kotlin-api:check", ":examples:check") }
tasks.named("assemble") { dependsOn(":java-api:assemble", ":kotlin-api:assemble", ":examples:assemble") }

extensions.extraProperties["bindingsDirectory"] = generated
extensions.extraProperties["nativeResourcesDirectory"] = staged
extensions.extraProperties["hostPlatform"] = platform
