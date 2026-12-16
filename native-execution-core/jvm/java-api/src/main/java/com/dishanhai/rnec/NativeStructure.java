package com.dishanhai.rnec;

import java.lang.ref.Cleaner;

public final class NativeStructure implements AutoCloseable {
    private final NativeContext owner;
    private final NativeHandle handle;
    private final Cleaner.Cleanable cleanup;

    NativeStructure(NativeContext owner, long context, long value) {
        this.owner = owner;
        handle = new NativeHandle(context, value);
        cleanup = handle.register(this);
    }

    public int encode(DirectBuffer target) {
        synchronized (target) {
            int size = NativeBindings.encodeStructure(owner.id(), handle.requireOpen(), target.writableAccess());
            if (size < 0) throw new NativeException(-size);
            return size;
        }
    }

    public int matchSnapshot(DirectBuffer data, int offset, int snapshotBytes, int output, int outputBytes) {
        synchronized (data) {
            return NativeBindings.matchStructure(owner.id(), handle.requireOpen(), data.writableAccess(),
                offset, snapshotBytes, output, outputBytes);
        }
    }

    @Override
    public void close() { cleanup.clean(); }
}
