package com.dishanhai.rnec.examples;

import com.dishanhai.rnec.Abi;
import com.dishanhai.rnec.DirectBuffer;
import java.util.function.IntUnaryOperator;

/** Captures the chosen block order on the caller's registered world thread. */
public final class WorldSnapshot implements AutoCloseable {
    private final Thread worldThread;
    private final int[] staging;
    private final DirectBuffer data;

    public WorldSnapshot(Thread worldThread, int blocks) {
        this.worldThread = worldThread;
        staging = new int[blocks];
        data = DirectBuffer.allocate(Math.addExact(Math.multiplyExact(blocks, Integer.BYTES), Abi.STRUCTURE_RESULT_BYTES));
    }

    public void capture(IntUnaryOperator blockId) {
        if (Thread.currentThread() != worldThread) throw new IllegalStateException("World snapshot requires the game thread");
        for (int index = 0; index < staging.length; index++) staging[index] = blockId.applyAsInt(index);
        data.putInts(0, staging);
    }

    public DirectBuffer data() { return data; }
    public int snapshotBytes() { return staging.length * Integer.BYTES; }

    @Override
    public void close() { data.close(); }
}
