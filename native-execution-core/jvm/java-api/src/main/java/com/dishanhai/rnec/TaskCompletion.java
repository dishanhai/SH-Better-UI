package com.dishanhai.rnec;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

final class TaskCompletion {
    private static final int MAX_BATCH = 256;
    private static final long MAX_IDLE_WAIT_NANOS = TimeUnit.MILLISECONDS.toNanos(100);
    private static final ThreadPoolExecutor PUMP = new ThreadPoolExecutor(0, Integer.MAX_VALUE, 2,
        TimeUnit.SECONDS, new SynchronousQueue<>(), runnable -> {
            Thread thread = new Thread(runnable, "rnec-completion");
            thread.setDaemon(true);
            thread.setContextClassLoader(ClassLoader.getPlatformClassLoader());
            return thread;
        });
    private static final ThreadLocal<ByteBuffer> POLL = ThreadLocal.withInitial(() ->
        ByteBuffer.allocateDirect(MAX_BATCH * Abi.POLL_RECORD_BYTES).order(ByteOrder.LITTLE_ENDIAN));

    private record Watch(NativeTask task, long id, CompletableFuture<DirectBuffer> result) {}
    private final NativeContext owner;
    private final ConcurrentHashMap<NativeTask, Watch> waiting = new ConcurrentHashMap<>();
    private final AtomicBoolean queued = new AtomicBoolean();

    TaskCompletion(NativeContext owner) { this.owner = owner; }

    CompletableFuture<DirectBuffer> watch(NativeTask task) {
        CompletableFuture<DirectBuffer> future = new CompletableFuture<>();
        waiting.put(task, new Watch(task, task.id(), future));
        future.whenComplete((result, failure) -> {
            waiting.remove(task);
            // Releasing a pending task sets its native cancellation token.
            task.close();
        });
        if (owner.isOpen()) schedule();
        else future.completeExceptionally(new NativeException(Status.CLOSED));
        return future;
    }

    private void schedule() {
        if (!waiting.isEmpty() && queued.compareAndSet(false, true)) PUMP.execute(this::collect);
    }

    private void collect() {
        try {
            ByteBuffer records = POLL.get();
            var batch = new ArrayList<Watch>(MAX_BATCH);
            long epoch = completionEpoch(0, 0);
            while (!waiting.isEmpty()) {
                for (Watch watch : waiting.values()) {
                    batch.add(watch);
                    if (batch.size() == MAX_BATCH) {
                        collectBatch(batch, records);
                        batch.clear();
                    }
                }
                if (!batch.isEmpty()) {
                    collectBatch(batch, records);
                    batch.clear();
                }
                if (!waiting.isEmpty()) epoch = completionEpoch(epoch, MAX_IDLE_WAIT_NANOS);
            }
        } catch (RuntimeException failure) {
            waiting.forEach((task, watch) -> settle(watch, null, failure));
        } finally {
            queued.set(false);
            schedule();
        }
    }

    private long completionEpoch(long observed, long timeout) {
        long epoch = NativeBindings.waitForCompletion(owner.id(), observed, timeout);
        if (epoch == 0) throw new NativeException(NativeBindings.lastStatus());
        return epoch;
    }

    private void collectBatch(ArrayList<Watch> batch, ByteBuffer records) {
        for (int row = 0; row < batch.size(); row++) {
            records.putLong(row * Abi.POLL_RECORD_BYTES + Abi.POLL_HANDLE_OFFSET, batch.get(row).id());
        }
        NativeException.check(NativeBindings.pollTasks(owner.id(), records, batch.size()));
        for (int row = 0; row < batch.size(); row++) {
            Watch watch = batch.get(row);
            if (watch.result().isDone()) continue;
            int base = row * Abi.POLL_RECORD_BYTES;
            int status = records.getInt(base + Abi.POLL_STATUS_OFFSET);
            if (status == Status.PENDING) continue;
            if (status != Status.OK) {
                settle(watch, null, new NativeException(status));
                continue;
            }
            DirectBuffer output = null;
            try {
                output = DirectBuffer.allocate(records.getInt(base + Abi.POLL_LENGTH_OFFSET));
                NativeException.check(watch.task().read(output));
                settle(watch, output, null);
            } catch (RuntimeException | OutOfMemoryError failure) {
                if (output != null) output.close();
                settle(watch, null, failure);
            }
        }
    }

    private void settle(Watch watch, DirectBuffer output, Throwable failure) {
        if (!waiting.remove(watch.task(), watch)) {
            if (output != null) output.close();
            return;
        }
        watch.task().close();
        // Inline Future continuations can block or submit further work. Keep polling independent.
        CompletableFuture.runAsync(() -> {
            if (failure != null) watch.result().completeExceptionally(failure);
            else if (!watch.result().complete(output)) output.close();
        });
    }

    void close() {
        waiting.forEach((task, watch) -> settle(watch, null, new NativeException(Status.CLOSED)));
    }
}
