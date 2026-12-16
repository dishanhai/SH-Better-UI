package com.dishanhai.rnec;

import java.util.ArrayList;
import java.util.List;

/** Groups Rust-owned allocations. Segments can be addressed independently and close as one group. */
public final class NativeArena implements AutoCloseable {
    private final NativeContext owner;
    private final List<NativeMemory> segments = new ArrayList<>();
    private boolean closed;

    NativeArena(NativeContext owner) { this.owner = owner; }

    public synchronized NativeMemory allocate(int size, int alignment) {
        if (closed) throw new NativeException(Status.CLOSED);
        NativeMemory segment = owner.allocate(size, alignment);
        segments.add(segment);
        return segment;
    }

    @Override
    public synchronized void close() {
        closed = true;
        for (int index = segments.size() - 1; index >= 0; index--) segments.get(index).close();
        segments.clear();
    }
}
