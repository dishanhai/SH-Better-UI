package com.dishanhai.rnec;

import java.lang.ref.Cleaner;

public final class NativeTask implements AutoCloseable {
    public record State(int status, int outputBytes) {}

    private final NativeContext owner;
    private final NativeHandle handle;
    private final Cleaner.Cleanable cleanup;

    NativeTask(NativeContext owner, long context, long value) {
        this.owner = owner;
        handle = new NativeHandle(context, value);
        cleanup = handle.register(this);
    }

    public State inspect() {
        long state = NativeBindings.inspect(owner.id(), id());
        return new State((int) state, (int) (state >>> 32));
    }

    public int cancel() { return NativeBindings.cancel(owner.id(), id()); }

    public int read(DirectBuffer output) {
        synchronized (output) {
            return NativeBindings.readTask(owner.id(), id(), output.writableAccess());
        }
    }

    NativeContext owner() { return owner; }
    long id() { return handle.requireOpen(); }

    @Override
    public void close() { cleanup.clean(); }
}
