package com.dishanhai.rnec;

import java.lang.ref.Cleaner;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

public final class NativeContext implements AutoCloseable {
    public record Options(int threads, int maxTasks, int maxBytes, boolean diagnostics) {
        public static Options defaults() {
            return new Options(Math.min(4, Runtime.getRuntime().availableProcessors()), 64, 64 * 1024 * 1024, false);
        }
    }

    public record Metrics(long measuredCalls, long measuredNanos, long copies, long bytes, long computeNanos,
                          long queueNanos, long poolAllocations, long poolHits, long poolBytes, long peakPoolBytes,
                          long liveHandles, long activeTasks, long activeWorkers, long finishedTasks,
                          long callP50Nanos, long callP95Nanos, long callP99Nanos) {}

    private final NativeHandle handle;
    private final Cleaner.Cleanable cleanup;
    private final TaskCompletion completion = new TaskCompletion(this);

    private NativeContext(Options options) {
        NativeLoader.ensureLoaded();
        handle = new NativeHandle(0, NativeBindings.openContext(options.threads(), options.maxTasks(),
            options.maxBytes(), options.diagnostics() ? 1 : 0));
        cleanup = handle.register(this);
    }

    public static NativeContext open() { return open(Options.defaults()); }
    public static NativeContext open(Options options) { return new NativeContext(Objects.requireNonNull(options)); }

    public static long capabilities() {
        NativeLoader.ensureLoaded();
        return NativeBindings.capabilities();
    }

    public enum Backend { SCALAR, SSE2, AVX2, AVX512, NEON }

    public static Backend integerBackend() {
        NativeLoader.ensureLoaded();
        return switch (NativeBindings.backend()) {
            case Abi.BACKEND_SCALAR -> Backend.SCALAR;
            case Abi.BACKEND_SSE2 -> Backend.SSE2;
            case Abi.BACKEND_AVX2 -> Backend.AVX2;
            case Abi.BACKEND_AVX512 -> Backend.AVX512;
            case Abi.BACKEND_NEON -> Backend.NEON;
            default -> throw new LinkageError("Unknown RNEC SIMD backend");
        };
    }

    public static int addI32(int a, int b) {
        NativeLoader.ensureLoaded();
        return NativeBindings.add(a, b);
    }

    public int execute(Operation operation, DirectBuffer data, int input, int inputBytes,
                       int output, int outputBytes, int parameter) {
        synchronized (data) {
            return NativeBindings.execute(id(), operation.id, data.writableAccess(), input, inputBytes, output, outputBytes, parameter);
        }
    }

    public Batch.Result execute(Batch batch, DirectBuffer data) {
        synchronized (data) {
            long result = NativeBindings.executeBatch(id(), batch.program, data.writableAccess());
            return new Batch.Result((int) result, (int) (result >>> 32) - 1);
        }
    }

    public int decompressLz4(DirectBuffer data, int input, int inputBytes, int output, int outputCapacity) {
        synchronized (data) {
            int bytes = NativeBindings.decompressLz4(id(), data.writableAccess(), input, inputBytes, output, outputCapacity);
            if (bytes < 0) throw new NativeException(-bytes);
            return bytes;
        }
    }

    public NativeMemory allocate(int size, int alignment) {
        long context = id();
        return new NativeMemory(this, context, NativeBindings.allocate(context, size, alignment), size);
    }

    public NativeArena arena() {
        id();
        return new NativeArena(this);
    }

    public NativeStructure compileStructure(DirectBuffer definition, int length) {
        return loadStructure(definition, length, true);
    }

    public NativeStructure loadStructure(DirectBuffer binary, int length) {
        return loadStructure(binary, length, false);
    }

    private NativeStructure loadStructure(DirectBuffer data, int length, boolean json) {
        synchronized (data) {
            long context = id();
            return new NativeStructure(this, context, NativeBindings.loadStructure(context, data.readOnlyAccess(), length, json ? 1 : 0));
        }
    }

    public NativeTask submit(Operation operation, DirectBuffer input, int offset, int inputBytes, int parameter,
                             int priority, Duration timeout, NativeTask dependency) {
        if (timeout != null && timeout.isNegative()) throw new IllegalArgumentException("Negative RNEC timeout");
        if (dependency != null && dependency.owner() != this) throw new IllegalArgumentException("Foreign task dependency");
        long deadline = timeout == null ? -1 : timeout.toNanos();
        synchronized (input) {
            long context = id();
            long task = NativeBindings.submit(context, operation.id, input.readOnlyAccess(), offset, inputBytes,
                parameter, priority, deadline, dependency == null ? 0 : dependency.id());
            return new NativeTask(this, context, task);
        }
    }

    public CompletableFuture<DirectBuffer> executeAsync(Operation operation, DirectBuffer input, int offset, int inputBytes,
                                                         int parameter, int priority, Duration timeout, NativeTask dependency) {
        NativeTask task = submit(operation, input, offset, inputBytes, parameter, priority, timeout, dependency);
        return completion.watch(task);
    }

    public Metrics metrics() {
        ByteBuffer data = ByteBuffer.allocateDirect(Abi.DIAGNOSTIC_WORDS * Long.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        NativeException.check(NativeBindings.diagnostics(id(), data));
        return new Metrics(data.getLong(), data.getLong(), data.getLong(), data.getLong(), data.getLong(),
            data.getLong(), data.getLong(), data.getLong(), data.getLong(), data.getLong(), data.getLong(),
            data.getLong(), data.getLong(), data.getLong(), data.getLong(), data.getLong(), data.getLong());
    }

    long id() { return handle.requireOpen(); }
    boolean isOpen() { return handle.isOpen(); }

    @Override
    public void close() {
        cleanup.clean();
        completion.close();
    }
}
