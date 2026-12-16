package com.dishanhai.rnec;

/** Choose a crossover from end-to-end measurements for the caller's input representation. */
public final class IntAddDispatcher {
    private final int nativeMinimum;

    public IntAddDispatcher(int nativeMinimum) {
        if (nativeMinimum < 1) throw new IllegalArgumentException("nativeMinimum");
        this.nativeMinimum = nativeMinimum;
    }

    public int execute(NativeContext context, DirectBuffer buffer, int input, int output, int count, int value) {
        if (count < 0) return Status.INVALID_ARGUMENT;
        int size = Math.multiplyExact(count, Integer.BYTES);
        if (count >= nativeMinimum) return context.execute(Operation.ADD_I32, buffer, input, size, output, size, value);
        context.id();
        synchronized (buffer) {
            var bytes = buffer.writableAccess();
            if (input < 0 || output < 0 || input > bytes.capacity() - size || output > bytes.capacity() - size
                || (size != 0 && input < output + size && output < input + size)) return Status.INVALID_ARGUMENT;
            for (int index = 0; index < size; index += Integer.BYTES) {
                bytes.putInt(output + index, bytes.getInt(input + index) + value);
            }
            return Status.OK;
        }
    }
}
