# Rust Native Execution Core

RNEC 是一个独立的 Rust、Java 17 和 Kotlin 原生执行工程。它提供专用原生调用、批量运算、受管理的直接缓冲区、持久 Rust 对象、原生任务队列和二进制命令流。运行时可用于普通 JVM 应用，也可通过适配器接收 Minecraft 在合法线程上采集的快照。

在 SH-Better-UI 根目录用项目附带的 Gradle 运行 Windows 构建。

```powershell
.\gradle-install\gradle-8.8\bin\gradle.bat -p native-execution-core build --no-daemon
.\gradle-install\gradle-8.8\bin\gradle.bat -p native-execution-core :examples:run --no-daemon
```

其他平台可使用已安装的 Gradle 8.8。Gradle 构建需要 JDK 17 或 21、Rust ≥ 1.89 和宿主平台的链接工具链。纯 Rust 检查可以直接运行。

```sh
cd native-execution-core
cargo test --locked --workspace
cargo build --locked --release -p rnec-jni
```

- [架构](docs/ARCHITECTURE.md)
- [Java、Kotlin 和 Rust API](docs/API_REFERENCE.md)
- [ABI 和命令格式](docs/ABI_SPECIFICATION.md)
- [内存与任务生命周期](docs/MEMORY_MODEL.md)
- [平台打包与游戏接入](docs/INTEGRATION_GUIDE.md)
- [实际基准结果](docs/PERFORMANCE.md)
