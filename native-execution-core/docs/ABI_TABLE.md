# IDL 生成表

ABI 指纹 `350e756a8f5756c8`。

| 运算 | ID | 输入步长 | 输出步长 | 记录 |
| --- | ---: | ---: | ---: | --- |
| `AddI32` | 1 | 4 | 4 | little-endian i32 + parameter, wrapping |
| `TransformPoints` | 2 | 32 | 8 | eight f32 per row: x y m00 m01 m10 m11 tx ty; two f32 out |
| `HitTest` | 3 | 24 | 4 | six f32: x y left top right bottom; i32 0/1 out, half-open |
| `Lerp` | 4 | 12 | 4 | three f32: start end fraction; one f32 out |
| `MatchPairs` | 5 | 8 | 4 | two i32 block IDs per row; i32 0/1 out |
| `Hash64` | 6 | 1 | 0 | FNV-1a over the byte range; one little-endian u64 out |
| `CircleSdf` | 7 | 12 | 4 | three f32: x y radius; f32 signed distance out |
| `TransformMat4` | 8 | 80 | 16 | four f32 coordinates, then row-major 4x4 f32 matrix; four f32 out |
| `CompressLz4` | 9 | 1 | 0 | byte range to u32 compressed length followed by raw LZ4 block |

| ABI 常量 | 数值 |
| --- | ---: |
| `ABI_VERSION` | 1 |
| `PROTOCOL_VERSION` | 1 |
| `COMMAND_MAGIC` | 1128615506 |
| `COMMAND_HEADER_BYTES` | 16 |
| `COMMAND_MAGIC_OFFSET` | 0 |
| `COMMAND_VERSION_OFFSET` | 4 |
| `COMMAND_COUNT_OFFSET` | 8 |
| `COMMAND_RESERVED_OFFSET` | 12 |
| `COMMAND_BYTES` | 32 |
| `COMMAND_OPERATION_OFFSET` | 0 |
| `COMMAND_INPUT_OFFSET` | 4 |
| `COMMAND_INPUT_LENGTH_OFFSET` | 8 |
| `COMMAND_OUTPUT_OFFSET` | 12 |
| `COMMAND_OUTPUT_LENGTH_OFFSET` | 16 |
| `COMMAND_PARAMETER_OFFSET` | 20 |
| `COMMAND_DEPENDENCY_OFFSET` | 24 |
| `COMMAND_FLAGS_OFFSET` | 28 |
| `COMMAND_PARALLEL` | 1 |
| `POLL_RECORD_BYTES` | 16 |
| `POLL_HANDLE_OFFSET` | 0 |
| `POLL_STATUS_OFFSET` | 8 |
| `POLL_LENGTH_OFFSET` | 12 |
| `STRUCTURE_RESULT_BYTES` | 16 |
| `STRUCTURE_MATCHES_OFFSET` | 0 |
| `STRUCTURE_MISMATCHES_OFFSET` | 4 |
| `STRUCTURE_FIRST_MISMATCH_OFFSET` | 8 |
| `STRUCTURE_SLOTS_OFFSET` | 12 |
| `DIAGNOSTIC_WORDS` | 17 |
| `BACKEND_SCALAR` | 0 |
| `BACKEND_SSE2` | 1 |
| `BACKEND_AVX2` | 2 |
| `BACKEND_AVX512` | 3 |
| `BACKEND_NEON` | 4 |
| `LZ4_HEADER_BYTES` | 4 |
| `LZ4_WORST_OVERHEAD` | 20 |
| `LZ4_WORST_PER_100` | 110 |
| `CAP_DIRECT` | 1 |
| `CAP_COMMANDS` | 2 |
| `CAP_TASKS` | 4 |
| `CAP_STRUCTURE` | 8 |
| `CAP_PARALLEL` | 16 |
| `CAP_MEMORY` | 32 |
| `OK` | 0 |
| `PENDING` | 1 |
| `INVALID_ARGUMENT` | 2 |
| `INVALID_HANDLE` | 3 |
| `UNSUPPORTED` | 4 |
| `BUFFER_TOO_SMALL` | 5 |
| `CLOSED` | 6 |
| `BACKPRESSURE` | 7 |
| `CANCELLED` | 8 |
| `DEADLINE` | 9 |
| `PANIC` | 10 |
| `DEPENDENCY` | 11 |
| `ALLOCATION` | 12 |
