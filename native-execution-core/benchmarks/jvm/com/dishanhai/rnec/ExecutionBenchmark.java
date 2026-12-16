package com.dishanhai.rnec;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.*;
import org.openjdk.jmh.infra.Blackhole;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Fork(1)
public class ExecutionBenchmark {
    @State(Scope.Thread)
    public static class Small {
        int left = 7;
        int right = 19;
        NativeContext context;
        DirectBuffer input;
        DirectBuffer cancelInput;
        NativeMemory memory;

        @Setup public void setup() {
            context = NativeContext.open(new NativeContext.Options(2, 8, 64 * 1024 * 1024, false));
            input = DirectBuffer.allocate(8);
            input.putInt(0, left);
            cancelInput = DirectBuffer.allocate(1024 * 1024);
            memory = context.allocate(8, 64);
            NativeException.check(memory.upload(input, 0, 4));
        }

        @TearDown public void close() {
            memory.close();
            input.close();
            cancelInput.close();
            context.close();
        }
    }

    @State(Scope.Thread)
    public static class Data {
        @Param({"1", "16", "256", "1024", "16384", "65536", "1000000"})
        int size;
        int payload;
        int[] source;
        int[] destination;
        byte[] arraySource;
        byte[] arrayOutput;
        DirectBuffer data;
        NativeContext context;
        Batch parallel;

        @Setup public void setup() {
            payload = Math.multiplyExact(size, Integer.BYTES);
            source = new int[size];
            destination = new int[size];
            arraySource = new byte[payload];
            arrayOutput = new byte[payload];
            ByteBuffer view = ByteBuffer.wrap(arraySource).order(ByteOrder.LITTLE_ENDIAN);
            for (int index = 0; index < size; index++) {
                source[index] = index * 17 + 7;
                view.putInt(source[index]);
            }
            data = DirectBuffer.allocate(payload * 2);
            data.putInts(0, source);
            context = NativeContext.open(new NativeContext.Options(4, 8, 64 * 1024 * 1024, false));
            var commands = Batch.builder();
            commands.add(Operation.ADD_I32, 0, payload, payload, payload, 9, null, true);
            parallel = commands.build();
        }

        @TearDown public void close() {
            context.close();
            data.close();
        }
    }

    @State(Scope.Thread)
    public static class Structures {
        @Param({"65536", "1000000"})
        int size;
        int[] observed;
        NativeContext context;
        NativeStructure template;
        DirectBuffer snapshot;

        @Setup public void setup() {
            observed = new int[size];
            for (int index = 7; index < size; index += 128) observed[index] = 17;
            context = NativeContext.open(new NativeContext.Options(4, 8, 64 * 1024 * 1024, false));
            byte[] json = ("{\"blocks\":[" + "0,".repeat(size - 1) + "0]}").getBytes(StandardCharsets.UTF_8);
            try (var input = DirectBuffer.allocate(json.length)) {
                input.putBytes(0, json);
                template = context.compileStructure(input, json.length);
            }
            snapshot = DirectBuffer.allocate(size * Integer.BYTES + Abi.STRUCTURE_RESULT_BYTES);
            snapshot.putInts(0, observed);
        }

        @TearDown public void close() {
            template.close();
            snapshot.close();
            context.close();
        }
    }

    @Benchmark public int jvmAdd(Small data) { return data.left + data.right; }
    @Benchmark public int jniNoop(Small data) { return NativeBindings.noop(); }
    @Benchmark public int jniAdd(Small data) { return NativeContext.addI32(data.left, data.right); }

    @Benchmark public int nativeHandle(Small data) {
        return data.memory.execute(Operation.ADD_I32, 0, 4, 4, 4, data.right);
    }

    @Benchmark public int asyncCollect(Small data) throws Exception {
        try (var result = data.context.executeAsync(Operation.ADD_I32, data.input, 0, 4, data.right, 0, null, null)
                .get(5, TimeUnit.SECONDS)) {
            return result.getInt(0);
        }
    }

    @Benchmark public int asyncCancel(Small data) {
        try (var task = data.context.submit(Operation.HASH64, data.cancelInput, 0, data.cancelInput.capacity(), 0, 0, null, null)) {
            task.cancel();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            int status;
            while ((status = task.inspect().status()) == Status.PENDING) {
                if (System.nanoTime() >= deadline) throw new IllegalStateException("Cancellation timed out");
                Thread.onSpinWait();
            }
            return status;
        }
    }

    @Benchmark public void jvmBatch(Data data, Blackhole blackhole) {
        for (int index = 0; index < data.size; index++) data.destination[index] = data.source[index] + 9;
        blackhole.consume(data.destination);
    }

    @Benchmark public int javaArrayJni(Data data) {
        NativeException.check(NativeBindings.executeArray(Operation.ADD_I32.id, data.arraySource, data.arrayOutput, 9));
        return data.arrayOutput[data.payload - 1];
    }

    @Benchmark public int directBatch(Data data) {
        NativeException.check(data.context.execute(Operation.ADD_I32, data.data, 0, data.payload, data.payload, data.payload, 9));
        return data.data.getInt(data.payload * 2 - 4);
    }

    @Benchmark public int directWithPreparation(Data data) {
        data.data.putInts(0, data.source);
        return directBatch(data);
    }

    @Benchmark public int commandParallel(Data data) {
        NativeException.check(data.context.execute(data.parallel, data.data).status());
        return data.data.getInt(data.payload * 2 - 4);
    }

    @Benchmark public int oneJniPerElement(Data data) {
        int sum = 0;
        for (int index = 0; index < data.size; index++) sum += NativeBindings.add(data.source[index], 9);
        return sum;
    }

    @Benchmark public long structureJVM(Structures data) {
        int first = -1;
        int count = 0;
        for (int index = 0; index < data.size; index++) {
            if (data.observed[index] != 0) {
                if (count == 0) first = index;
                count++;
            }
        }
        return ((long) count << 32) | Integer.toUnsignedLong(first);
    }

    @Benchmark public long structureNative(Structures data) {
        int boundary = data.size * Integer.BYTES;
        NativeException.check(data.template.matchSnapshot(data.snapshot, 0, boundary, boundary, Abi.STRUCTURE_RESULT_BYTES));
        int count = data.snapshot.getInt(boundary + Abi.STRUCTURE_MISMATCHES_OFFSET);
        int first = data.snapshot.getInt(boundary + Abi.STRUCTURE_FIRST_MISMATCH_OFFSET);
        return ((long) count << 32) | Integer.toUnsignedLong(first);
    }

    @Benchmark public long structureWithPreparation(Structures data) {
        data.snapshot.putInts(0, data.observed);
        return structureNative(data);
    }
}
