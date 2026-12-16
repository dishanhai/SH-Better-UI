package com.dishanhai.rnec;

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class NativeIntegrationTest {
    @Test
    void abiAndDirectBatchLayout() {
        try (var context = NativeContext.open(); var data = DirectBuffer.allocate(1 + 4 * 4)) {
            assertEquals(Abi.ABI_VERSION, NativeBindings.abiVersion());
            assertEquals(Abi.FINGERPRINT, NativeBindings.fingerprint());
            assertEquals(Abi.CAP_DIRECT, NativeContext.capabilities() & Abi.CAP_DIRECT);
            assertEquals(Integer.MIN_VALUE, NativeContext.addI32(Integer.MAX_VALUE, 1));
            data.putInts(1, new int[] {Integer.MAX_VALUE, -3});
            assertEquals(Status.OK, context.execute(Operation.ADD_I32, data, 1, 8, 9, 8, 2));
            assertEquals(Integer.MIN_VALUE + 1, data.getInt(9));
            assertEquals(-1, data.getInt(13));
            assertEquals(Status.INVALID_ARGUMENT, context.execute(Operation.ADD_I32, data, 1, 8, 5, 8, 2));
            assertEquals(Status.INVALID_ARGUMENT, context.execute(Operation.ADD_I32, data, 1, 5, 9, 8, 2));
            assertEquals(Status.BUFFER_TOO_SMALL, context.execute(Operation.ADD_I32, data, 1, 8, 9, 4, 2));
            assertEquals(Status.INVALID_ARGUMENT,
                NativeBindings.execute(context.id(), Operation.ADD_I32.id, ByteBuffer.allocate(8), 0, 4, 4, 4, 1));

            var program = Batch.builder();
            Batch.Command first = program.add(Operation.ADD_I32, 1, 4, 5, 4, 2, null, true);
            program.add(Operation.ADD_I32, 5, 4, 9, 4, 3, first, false);
            assertTrue(context.execute(program.build(), data).isOk());
            assertEquals(Integer.MIN_VALUE + 4, data.getInt(9));

            var invalid = Batch.builder();
            invalid.add(Operation.ADD_I32, 1, 4, 5, 4, 100, null, false);
            invalid.add(Operation.ADD_I32, 9, 4, 16, 4, 3, null, false);
            assertEquals(new Batch.Result(Status.INVALID_ARGUMENT, 1), context.execute(invalid.build(), data));
            assertEquals(Integer.MIN_VALUE + 1, data.getInt(5));
        }
    }

    @Test
    void contextIsolationAndNativePoolReuse() {
        var options = new NativeContext.Options(1, 4, 128, true);
        try (var first = NativeContext.open(options); var second = NativeContext.open(options);
             var direct = DirectBuffer.allocate(24); var arena = first.arena()) {
            direct.putInt(0, 41);
            try (var buffer = arena.allocate(128, 64)) {
                assertEquals(Status.OK, buffer.upload(direct, 0, 4));
                assertEquals(Status.OK, buffer.execute(Operation.ADD_I32, 0, 4, 4, 4, 1));
                assertEquals(Status.OK, buffer.download(direct, 4, 4));
                assertEquals(42, direct.getInt(0));
                assertEquals(Status.BACKPRESSURE, assertThrows(NativeException.class, () -> first.allocate(1, 1)).status());
            }
            try (var recycled = first.allocate(128, 64)) {
                assertEquals(Status.OK, recycled.download(direct, 4, 4));
                assertEquals(0, direct.getInt(0));
                assertEquals(1L, first.metrics().poolHits());
            }
            long handle = NativeBindings.allocate(first.id(), 128, 64);
            assertEquals(Status.INVALID_HANDLE, NativeBindings.release(second.id(), handle));
            assertEquals(Status.INVALID_HANDLE, NativeBindings.inspect(first.id(), handle));
            assertEquals(Status.OK, NativeBindings.release(first.id(), handle));
            assertEquals(Status.INVALID_HANDLE, NativeBindings.release(first.id(), handle));
            assertEquals(0L, first.metrics().liveHandles());
        }
    }

    @Test
    void snapshotsDependenciesDeadlineBackpressureAndFuture() throws Exception {
        var options = new NativeContext.Options(2, 2, 1024 * 1024, true);
        try (var context = NativeContext.open(options); var input = DirectBuffer.allocate(4)) {
            input.putInt(0, 12);
            try (var dependency = context.submit(Operation.ADD_I32, input, 0, 4, 3, 0, null, null)) {
                var future = context.executeAsync(Operation.ADD_I32, input, 0, 4, 5, 4, null, dependency);
                input.putInt(0, 99);
                try (var output = future.get(3, TimeUnit.SECONDS)) {
                    assertEquals(17, output.getInt(0));
                }
            }
            try (var expired = context.submit(Operation.ADD_I32, input, 0, 4, 0, 0, Duration.ZERO, null);
                 var downstream = context.submit(Operation.ADD_I32, input, 0, 4, 0, 0, null, expired)) {
                assertEquals(Status.DEADLINE, await(expired));
                assertEquals(Status.DEPENDENCY, await(downstream));
                assertEquals(Status.BACKPRESSURE, assertThrows(NativeException.class,
                    () -> context.submit(Operation.ADD_I32, input, 0, 4, 0, 0, null, null)).status());
            }
        }
    }

    @Test
    void concurrentReadExecuteAndCloseHaveBoundedLifetimes() throws Exception {
        var context = NativeContext.open(new NativeContext.Options(2, 16, 64 * 1024 * 1024, true));
        var executor = Executors.newFixedThreadPool(4);
        try (context; var direct = DirectBuffer.allocate(8 * 1024 * 1024)) {
            var started = new CountDownLatch(4);
            var release = new CountDownLatch(1);
            List<java.util.concurrent.Future<?>> workers = new ArrayList<>();
            for (int index = 0; index < 4; index++) {
                workers.add(executor.submit(() -> {
                    try (var task = context.submit(Operation.HASH64, direct, 0, direct.capacity(), 0, 0, null, null)) {
                        started.countDown();
                        assertTrue(release.await(5, TimeUnit.SECONDS));
                        try {
                            task.cancel();
                            task.inspect();
                        } catch (NativeException closed) {
                            assertEquals(Status.CLOSED, closed.status());
                        }
                    }
                    return null;
                }));
            }
            assertTrue(started.await(5, TimeUnit.SECONDS));
            release.countDown();
            context.close();
            for (var worker : workers) worker.get(5, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void batchPollAndArrayComparison() throws Exception {
        try (var context = NativeContext.open(); var input = DirectBuffer.allocate(4)) {
            input.putInt(0, 38);
            byte[] array = {38, 0, 0, 0};
            byte[] output = new byte[4];
            assertEquals(Status.OK, NativeBindings.executeArray(Operation.ADD_I32.id, array, output, 4));
            assertArrayEquals(new byte[] {42, 0, 0, 0}, output);
            try (var task = context.submit(Operation.ADD_I32, input, 0, 4, 4, 0, null, null)) {
                assertEquals(Status.OK, await(task));
                var records = ByteBuffer.allocateDirect(Abi.POLL_RECORD_BYTES).order(ByteOrder.LITTLE_ENDIAN);
                records.putLong(Abi.POLL_HANDLE_OFFSET, task.id());
                assertEquals(Status.OK, NativeBindings.pollTasks(context.id(), records, 1));
                assertEquals(Status.OK, records.getInt(Abi.POLL_STATUS_OFFSET));
                assertEquals(4, records.getInt(Abi.POLL_LENGTH_OFFSET));
            }
        }
    }

    @Test
    void loadsSameLibraryFromTwoClassLoaders() throws Exception {
        assertEquals("windows-aarch64", NativeLoader.platform("Windows 11", "ARM64"));
        assertEquals("linux-x86_64", NativeLoader.platform("Linux", "amd64"));
        assertEquals("macos-aarch64", NativeLoader.platform("Mac OS X", "aarch64"));
        assertThrows(LinkageError.class, () -> NativeLoader.platform("Linux", "sparc"));
        URL api = NativeContext.class.getProtectionDomain().getCodeSource().getLocation();
        URL resources = new File(System.getProperty("rnec.testResources")).toURI().toURL();
        try (var first = new URLClassLoader(new URL[] {api, resources}, ClassLoader.getPlatformClassLoader());
             var second = new URLClassLoader(new URL[] {api, resources}, ClassLoader.getPlatformClassLoader())) {
            for (URLClassLoader loader : List.of(first, second)) {
                Class<?> context = Class.forName(NativeContext.class.getName(), true, loader);
                assertEquals(42, context.getMethod("addI32", int.class, int.class).invoke(null, 23, 19));
            }
        }
    }

    @Test
    void aFutureContinuationCanWaitForAnotherNativeResult() throws Exception {
        try (var context = NativeContext.open(); var input = DirectBuffer.allocate(4)) {
            input.putInt(0, 1);
            int value = context.executeAsync(Operation.ADD_I32, input, 0, 4, 3, 0, null, null)
                .thenApply(first -> {
                    try (first; var second = context.executeAsync(Operation.ADD_I32, first, 0, 4, 38, 0, null, null).join()) {
                        return second.getInt(0);
                    }
                }).get(5, TimeUnit.SECONDS);
            assertEquals(42, value);
        }
    }

    @Test
    void completionEventsDeliverConcurrentFutures() throws Exception {
        try (var context = NativeContext.open(new NativeContext.Options(4, 32, 65536, false));
             var input = DirectBuffer.allocate(4)) {
            input.putInt(0, 9);
            List<java.util.concurrent.CompletableFuture<DirectBuffer>> futures = new ArrayList<>();
            for (int index = 0; index < 32; index++) {
                futures.add(context.executeAsync(Operation.ADD_I32, input, 0, 4, index, 0, null, null));
            }
            for (int index = 0; index < futures.size(); index++) {
                try (var output = futures.get(index).get(5, TimeUnit.SECONDS)) {
                    assertEquals(9 + index, output.getInt(0));
                }
            }
        }
    }

    @Test
    void lz4UsesTheGeneratedLayoutAndValidatesThePrefix() {
        var options = new NativeContext.Options(1, 8, 16384, true);
        byte[] input = new byte[257];
        java.util.Arrays.fill(input, (byte) 17);
        int maximum = Operation.COMPRESS_LZ4.outputBytes(input.length);
        try (var context = NativeContext.open(options); var data = DirectBuffer.allocate(2 * input.length + maximum)) {
            data.putBytes(0, input);
            assertEquals(Status.OK, NativeOperations.compressLz4(context, data, 0, input.length, input.length, 0));
            int compressed = Abi.LZ4_HEADER_BYTES + data.getInt(input.length);
            int output = input.length + maximum;
            assertEquals(input.length, context.decompressLz4(data, input.length, compressed, output, input.length));
            byte[] result = new byte[input.length];
            data.getBytes(output, result);
            assertArrayEquals(input, result);
            data.putInt(input.length, -1);
            assertEquals(Status.INVALID_ARGUMENT, assertThrows(NativeException.class,
                () -> context.decompressLz4(data, input.length, compressed, output, input.length)).status());
            var metrics = context.metrics();
            assertEquals(3, metrics.measuredCalls());
            assertTrue(metrics.callP99Nanos() >= metrics.callP50Nanos());
        }
    }

    @Test
    void repeatedUseKeepsNativePoolWithinBudget() {
        try (var context = NativeContext.open(new NativeContext.Options(1, 8, 16384, true))) {
            for (int index = 0; index < 2048; index++) {
                try (var memory = context.allocate(16384, 64)) {
                    assertEquals(16384, memory.capacity());
                }
            }
            var stats = context.metrics();
            assertEquals(0, stats.liveHandles());
            assertEquals(1, stats.poolAllocations());
            assertEquals(2047, stats.poolHits());
            assertEquals(16384, stats.peakPoolBytes());
        }
    }

    private static int await(NativeTask task) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            int status = task.inspect().status();
            if (status != Status.PENDING) return status;
            Thread.sleep(1);
        }
        fail("Task did not finish");
        return Status.PENDING;
    }
}
