# RNEC 接入与打包

本地构建用 `gradle -p native-execution-core build`。从仓库根目录运行，可使用项目附带的 Gradle 8.8。编译时采用 Java 17 字节码，测试进程通过 `-Xcheck:jni` 校验 JNI。保存调试符号可用 `cargo build --locked --profile profiling -p rnec-jni`。

Gradle 产出 `java-api`、`kotlin-api` 以及当前宿主对应的 `java-api` 分类 JAR。运行时类路径需要 API JAR 和匹配平台分类 JAR。Kotlin 应用额外依赖 Kotlin API。坐标示例使用 Gradle Kotlin DSL。

```kotlin
dependencies {
    implementation("com.dishanhai.rnec:java-api:0.1.0")
    runtimeOnly("com.dishanhai.rnec:java-api:0.1.0:windows-x86_64")
}
```

| 系统 | 分类后缀 | 文件 |
| --- | --- | --- |
| Windows | `windows-x86_64`、`windows-aarch64` | `rnec.dll` |
| Linux | `linux-x86_64`、`linux-aarch64` | `librnec.so` |
| macOS | `macos-x86_64`、`macos-aarch64` | `librnec.dylib` |

加载器从 `META-INF/rnec/<platform>/` 读取二进制和 SHA-256 文件，验证后写入按内容哈希划分的缓存。默认缓存为用户目录下 `.cache/rnec`，可用 `-Drnec.cacheDir` 指定路径。多个独立类加载器竞争同一绝对路径时，库用校验后的独立副本加载。可用 `-Drnec.library=<绝对路径>` 加载受信任的自定义库，仍进行 ABI 握手。Linux CI 以 Ubuntu 22.04 构建，并检查动态依赖和 glibc 2.35 符号上限。macOS 配置最低部署目标 11.0。

Java 24 及更高版本可以用 `--enable-native-access=ALL-UNNAMED` 为类路径上的 JNI 接入显式授权。ModLauncher 等模块化宿主按实际加载模块指定授权。[OpenJDK JEP 472](https://openjdk.org/jeps/472)

六平台工作流汇集平台资源，只有手工触发、选择发布且运行在 `main` 才向 GitHub Packages 发布。工作流保留授权范围为读取源码和发布包。开发机可先用 `:java-api:publishToMavenLocal :kotlin-api:publishToMavenLocal` 验证 Maven 工件。

## Minecraft、GT 与 UUK

运行 `gradle -p native-execution-core :examples:run`。GT 示范将 JSON 编译成 BIN，重新载入为持久 Rust 对象，再对同一槽顺序的世界快照返回匹配数、错块数和首个错块。UUK 示范把仿射变换和半开矩形命中放在一次命令提交中，并让命中操作依赖上一步的坐标。

Forge 和 NeoForge 可共用普通 Java 接口和 `WorldSnapshot` 模式。创建快照时固定方块 ID 和坐标的排列，使用服务器或客户端允许的线程读取世界。纯快照数据可交给 Rust，读取结果后由所属游戏线程决定状态变化。将普通 API 和平台资源放在同一 ModLauncher 可见的类加载范围，并让实际加载器发现它们。实例卸载时关闭任务及上下文。现有 UUK WebAssembly 核心与本工程独立构建。

在 Rust 工程目录可以运行 `cargo run --locked -p rnec-core --example compile-structure -- structure.json structure.bin` 预编译模板。运行时用 `NativeContext.loadStructure` 加载生成的 BIN。

## 依赖

Rust 运行时使用 Rayon、jni-sys、serde_json 和 memmap2 的 MIT 或 Apache-2.0 许可，以及 MIT 许可的 lz4_flex。Criterion 为 MIT 或 Apache-2.0，JMH 为 GPLv2 加 Classpath Exception，均只用于基准。Kotlin 运行时和 kotlinx.coroutines 采用 Apache-2.0。版本由 Cargo.lock 和 Gradle 构建文件固定。
