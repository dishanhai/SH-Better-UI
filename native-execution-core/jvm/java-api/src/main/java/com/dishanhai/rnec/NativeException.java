package com.dishanhai.rnec;

public final class NativeException extends RuntimeException {
    private final int status;

    NativeException(int status) {
        super(Status.name(status));
        this.status = status;
    }

    public int status() {
        return status;
    }

    static void check(int status) {
        if (status != Status.OK) throw new NativeException(status);
    }
}
