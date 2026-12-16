package com.dishanhai.rnec;

import java.lang.ref.Cleaner;

/** Rust-owned, aligned memory. Contents are accessible through explicit copies or native execution. */
public final class NativeMemory implements AutoCloseable {
    private final NativeContext owner;
    private final NativeHandle handle;
    private final Cleaner.Cleanable cleanup;
    private final int size;

    NativeMemory(NativeContext owner, long context, long value, int size) {
        this.owner = owner;
        this.size = size;
        handle = new NativeHandle(context, value);
        cleanup = handle.register(this);
    }

    public int capacity() { return size; }

    public int upload(DirectBuffer source, int targetOffset, int length) {
        synchronized (source) {
            return NativeBindings.transfer(owner.id(), handle.requireOpen(), source.readOnlyAccess(), targetOffset, length, 1);
        }
    }

    public int download(DirectBuffer target, int sourceOffset, int length) {
        synchronized (target) {
            return NativeBindings.transfer(owner.id(), handle.requireOpen(), target.writableAccess(), sourceOffset, length, 0);
        }
    }

    public int execute(Operation operation, int input, int inputBytes, int output, int outputBytes, int parameter) {
        return NativeBindings.runNative(owner.id(), handle.requireOpen(), operation.id, input, inputBytes, output, outputBytes, parameter);
    }

    @Override
    public void close() { cleanup.clean(); }
}
