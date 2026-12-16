<!-- Author: dishanhai -->
# 2026-11-30 RNEC 原生执行工程归档

在 SH-Better-UI 中建立独立的 Cargo Workspace 和 Gradle Kotlin DSL 工程。通用计算放进 `native/core`，JNI 只负责参数校验、引用查找、缓冲区借用和状态转换。旧 UUK 的生命周期、状态和调度仍由现有 WebAssembly 核心提供。

| 位置 | 变更及原因 |
| --- | --- |
| `abi`、`tools/bindgen` | 用同一 IDL 生成两端签名、状态、操作表、Java 包装、Kotlin DSL 和接口文档 |
| `native/core` | 接入带代际槽、对齐内存池、命令校验、SIMD、Rayon、结构快照、二进制编解码与诊断 |
| `native/jni-bridge` | 集中注册方法、限制原生内存借用范围、隔离可捕获 panic |
| `jvm` | 提供 Java 17 API、带校验的加载器、批量任务回收、Kotlin 协程取消以及平台分类 JAR |
| `examples`、`benchmarks`、`fuzz` | 提供可运行的快照和几何链路，实测 Java、JNI 和 Rust 路径 |
| `.github/workflows/rnec.yml` | 建立六平台构建、Linux 动态依赖检查、协议 ASan fuzz 和手动 Maven 发布 |

Windows x86-64 上，JDK 17 和 21 的 Gradle 构建通过 10 项 Java JNI 和 2 项 Kotlin 测试，Rust 通过 11 项测试和 Clippy。Windows 分类 JAR 的 SHA-256 与构建输出吻合，Java 类文件为版本 61。JDK 25 加载打包 JAR 后运行了 GT 快照和 UUK 几何示例。本地 Maven 仓库验证了 API、源码和 Windows 分类工件。

其余五个交付目标通过 Cargo 交叉类型检查。本机 Windows ARM64 链接在 MSVC 报出缺少目标架构的 `msvcrt.lib` 时停止。Linux 覆盖率 fuzz 和 ASan、六平台远程工作流与真实 ModLauncher 验收需要相应环境。

实际性能结果、运行环境和复测命令见 [PERFORMANCE.md](PERFORMANCE.md)。跨平台与游戏客户端的待验收事项见仓库的 [TODO.md](../../TODO.md)。
