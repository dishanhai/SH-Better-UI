package com.dishanhai.rnec;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;

/** JVM-owned, little-endian direct memory with a view that stays inside the library. */
public final class DirectBuffer implements AutoCloseable {
    private ByteBuffer bytes;
    private boolean frozen;

    private DirectBuffer(ByteBuffer bytes) {
        this.bytes = bytes;
    }

    public static DirectBuffer allocate(int size) {
        return new DirectBuffer(ByteBuffer.allocateDirect(size).order(ByteOrder.LITTLE_ENDIAN));
    }

    public synchronized int capacity() { return readOnlyAccess().capacity(); }

    public synchronized DirectBuffer freeze() {
        readOnlyAccess();
        frozen = true;
        return this;
    }

    public synchronized int getInt(int offset) { return readOnlyAccess().getInt(offset); }
    public synchronized long getLong(int offset) { return readOnlyAccess().getLong(offset); }
    public synchronized float getFloat(int offset) { return readOnlyAccess().getFloat(offset); }

    public synchronized void putInt(int offset, int value) { writableAccess().putInt(offset, value); }
    public synchronized void putFloat(int offset, float value) { writableAccess().putFloat(offset, value); }
    public synchronized void putBytes(int offset, byte[] source) { writableAccess().put(offset, source); }
    public synchronized void getBytes(int offset, byte[] destination) { readOnlyAccess().get(offset, destination); }

    public synchronized void putInts(int offset, int[] source) {
        ByteBuffer data = writableAccess();
        Objects.checkFromIndexSize(offset, Math.multiplyExact(source.length, Integer.BYTES), data.capacity());
        data.slice(offset, source.length * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(source);
    }

    /** Copies the remaining bytes without advancing the caller's position. */
    public synchronized void putBytes(int offset, ByteBuffer source) {
        ByteBuffer data = writableAccess();
        data.slice(offset, source.remaining()).put(source.duplicate());
    }

    ByteBuffer readOnlyAccess() {
        if (bytes == null) throw new NativeException(Status.CLOSED);
        return bytes;
    }

    ByteBuffer writableAccess() {
        if (frozen) throw new java.nio.ReadOnlyBufferException();
        return readOnlyAccess();
    }

    @Override
    public synchronized void close() {
        bytes = null;
    }
}
