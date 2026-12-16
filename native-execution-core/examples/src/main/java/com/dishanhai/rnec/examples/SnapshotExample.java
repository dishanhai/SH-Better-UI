package com.dishanhai.rnec.examples;

import com.dishanhai.rnec.Abi;
import com.dishanhai.rnec.Batch;
import com.dishanhai.rnec.DirectBuffer;
import com.dishanhai.rnec.NativeContext;
import com.dishanhai.rnec.Operation;
import com.dishanhai.rnec.Status;
import java.nio.charset.StandardCharsets;

public final class SnapshotExample {
    private SnapshotExample() {}

    public static void main(String[] args) {
        try (var runtime = NativeContext.open()) {
            structure(runtime);
            geometry(runtime);
        }
    }

    private static void structure(NativeContext runtime) {
        byte[] json = "{\"blocks\":[42,null,19,21]}".getBytes(StandardCharsets.UTF_8);
        try (var definition = DirectBuffer.allocate(json.length);
             var binary = DirectBuffer.allocate(64);
             var world = new WorldSnapshot(Thread.currentThread(), 4)) {
            definition.putBytes(0, json);
            int size;
            try (var compiled = runtime.compileStructure(definition.freeze(), json.length)) {
                size = compiled.encode(binary);
            }
            try (var pattern = runtime.loadStructure(binary.freeze(), size)) {
                int[] blockIds = {42, 900, 19, 7};
                world.capture(index -> blockIds[index]);
                int output = world.snapshotBytes();
                int status = pattern.matchSnapshot(world.data(), 0, world.snapshotBytes(), output, Abi.STRUCTURE_RESULT_BYTES);
                if (status != Status.OK || world.data().getInt(output + Abi.STRUCTURE_MATCHES_OFFSET) != 2
                    || world.data().getInt(output + Abi.STRUCTURE_FIRST_MISMATCH_OFFSET) != 3) {
                    throw new IllegalStateException("Structure snapshot mismatch");
                }
                System.out.println("GT snapshot: 2 matches, first mismatch at slot 3");
            }
        }
    }

    private static void geometry(NativeContext runtime) {
        try (var data = DirectBuffer.allocate(32 + 24 + 4)) {
            float[] row = {2, 3, 1, 0, 0, 1, 5, 7};
            for (int index = 0; index < row.length; index++) data.putFloat(index * Float.BYTES, row[index]);
            data.putFloat(48, 10);
            data.putFloat(52, 11);
            var batch = Batch.builder();
            var transform = batch.add(Operation.TRANSFORM_POINTS, 0, 32, 32, 8, 0, null, false);
            batch.add(Operation.HIT_TEST, 32, 24, 56, 4, 0, transform, false);
            var result = runtime.execute(batch.build(), data);
            if (!result.isOk() || data.getFloat(32) != 7 || data.getFloat(36) != 10 || data.getInt(56) != 1) {
                throw new IllegalStateException("UUK geometry mismatch");
            }
            System.out.println("UUK geometry: (2, 3) -> (7, 10), inside the rectangle");
        }
    }
}
