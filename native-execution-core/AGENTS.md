<!-- Author: dishanhai -->
# RNEC 工程规则

- 在本目录使用 Cargo Workspace 与独立 Gradle 构建。Rust Core 只依赖 Rust 库，JNI 层处理边界，Java 提供稳定接入，Kotlin 基于 Java API 编排协程与命令。
- 修改操作 ID、字段或 JNI 方法时先改 `abi/rnec.idl`。生成物进入构建目录，更新归档的 ABI 表，并同时跑 Rust 与 JVM 协议测试。
- 创建任何 Rust 切片前确认所有权、并发访问和字节范围。公开 JVM API 只允许通过受管理的直接缓冲区访问零拷贝路径。异步任务应独立拥有其输入与结果。
- 先跑 `cargo test --locked --workspace`，再用 Gradle `build` 运行 JNI 集成、Kotlin 与适配器示例。性能变动用 Criterion 或 JMH 在相同输入上比较，记录平台及端到端成本。
- Maven 分类包由六个平台的构建结果组成。改动 JNI 或加载器时在各发行目标做加载与执行验证，区分 CI 目标和本机结果。
