package com.dishanhai.rnec;

import java.lang.ref.Cleaner;
import java.util.concurrent.atomic.AtomicLong;

final class NativeHandle implements Runnable {
    private static final Cleaner CLEANER = Cleaner.create();
    private final AtomicLong handle;
    private final long context;

    NativeHandle(long context, long value) {
        this.context = context;
        if (value == 0) throw new NativeException(NativeBindings.lastStatus());
        handle = new AtomicLong(value);
    }

    Cleaner.Cleanable register(Object owner) {
        return CLEANER.register(owner, this);
    }

    long requireOpen() {
        long value = handle.get();
        if (value == 0) throw new NativeException(Status.CLOSED);
        return value;
    }

    boolean isOpen() {
        return handle.get() != 0;
    }

    @Override
    public void run() {
        long value = handle.getAndSet(0);
        if (value != 0) NativeBindings.release(context == 0 ? value : context, value);
    }
}
