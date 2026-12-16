# RNEC API

Java 和 Kotlin 共用 `Operation`、`Abi` 和 `Status`。线程、活跃任务和字节预算由 `NativeContext.Options` 设定。每批输入、输出是同一缓冲区中的独立字节区间，默认字节序为小端。

## Java 17

```java
import com.dishanhai.rnec.*;

try (var context = NativeContext.open(); var memory = DirectBuffer.allocate(16)) {
    memory.putInts(0, new int[] {20, 41});
    int status = NativeOperations.addI32(context, memory, 0, 8, 8, 1);
    if (status != Status.OK) throw new IllegalStateException(Status.name(status));
    System.out.println(memory.getInt(12)); // 42
}
```

- `NativeContext.addI32` 是专用标量 JNI 接口。`NativeContext.execute` 批量执行一个操作，`NativeOperations` 提供由 IDL 生成的具名方法。`Operation.outputBytes` 给出输出容量。
- `Batch.builder().add(...)` 生成可复用的命令缓冲区。依赖参数引用同一 Builder 中较早的命令。完成后用 `NativeContext.execute(batch, data)` 读取状态和零基错误索引。
- `DirectBuffer` 支持定长原始字段、字节和整数批量读写。`freeze()` 将缓冲区固化为只读输入。
- `allocate(size, alignment)` 返回对齐的持久 Rust 缓冲区。`NativeMemory.upload/download` 从或向 JVM 缓冲区的零偏移处复制，原生区的字节偏移由参数指定。对同一持久缓冲区的 `execute` 可复用数据。Arena 将若干独立缓冲区作为分段内存统一关闭。
- `compileStructure` 接收 UTF-8 JSON，`encode` 得到版本化 BIN，`loadStructure` 加载为持久结构，`matchSnapshot` 对比同序的快照。
- `compressLz4` 是可批处理的操作。`decompressLz4` 校验长度头后解码，返回实际解压字节数。
- `submit` 返回可查询、取消、读回和关闭的 `NativeTask`。可选依赖属于同一上下文。状态为 `PENDING` 时等待下一次查询。传入的超时用 `Duration` 指定，从提交开始计时，零时长立即过期。
- `executeAsync` 返回 `CompletableFuture<DirectBuffer>`，库会自动释放原生任务。成功完成后接收者拥有返回缓冲区。手工任务可反复 `read`，直到主动关闭。
- `execute` 的预期计算失败使用状态码。创建、诊断和变长结果接口通过带 `status()` 的 `NativeException` 报告失败。原生库和 ABI 错误使用 `LinkageError`。

## Kotlin

```kotlin
import com.dishanhai.rnec.*

suspend fun calculate(): Int = NativeRuntime().use { runtime ->
    DirectBuffer.allocate(12).use { data ->
        data.putInt(0, 40)
        val batch = runtime.batch {
            addI32(Span(0, 4), Span(4, 4), parameter = 1)
        }
        check(runtime.execute(batch, data).isOk)
        runtime.executeAsync(Operation.ADD_I32, data, Span(4, 4), parameter = 1).use {
            it.getInt(0)
        }
    }
}
```

IDL 为每个操作生成 Kotlin 同步入口和批量 DSL 方法。Kotlin 的挂起 API 复用 Java Future，协程取消时释放待完成任务。

## Rust

- `compute::execute` 接收 Rust 切片。`execute_controlled` 可传入线程池和取消检查。`spatial::SpatialIndex` 是零分配查询的不可变二维索引。
- `command::execute` 校验并执行小端命令流。`scheduler::Scheduler` 负责按上下文预算调度 Rust 所有的任务。
- `codec` 提供 VarInt、ZigZag、Delta、位打包、随机索引、字典去重、LZ4 和只读文件映射。调用方须保证映射文件在映射期间不可变。
- `structure::Structure` 提供 JSON 编译、稀疏 BIN、载入与批量快照匹配。
