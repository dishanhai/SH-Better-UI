package com.dishanhai.rnec;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

public final class Batch {
    final ByteBuffer program;

    private Batch(ByteBuffer program) {
        this.program = program;
    }

    public static Builder builder() { return new Builder(); }

    public record Result(int status, int commandIndex) {
        public boolean isOk() { return status == Status.OK; }
    }

    public static final class Command {
        private final Builder owner;
        private final int index;

        private Command(Builder owner, int index) {
            this.owner = owner;
            this.index = index;
        }
    }

    private record Record(Operation op, int input, int inputBytes, int output, int outputBytes,
                          int parameter, int dependency, boolean parallel) {}

    public static final class Builder {
        private final List<Record> commands = new ArrayList<>();

        public Command add(Operation op, int input, int inputBytes, int output, int outputBytes,
                           int parameter, Command dependsOn, boolean parallel) {
            if (input < 0 || inputBytes < 0 || output < 0 || outputBytes < 0) {
                throw new IllegalArgumentException("Negative command range");
            }
            if (dependsOn != null && dependsOn.owner != this) throw new IllegalArgumentException("Foreign command dependency");
            int index = commands.size();
            commands.add(new Record(java.util.Objects.requireNonNull(op), input, inputBytes, output, outputBytes,
                parameter, dependsOn == null ? -1 : dependsOn.index, parallel));
            return new Command(this, index);
        }

        public Batch build() {
            int bytes = Math.addExact(Abi.COMMAND_HEADER_BYTES, Math.multiplyExact(commands.size(), Abi.COMMAND_BYTES));
            ByteBuffer buffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.LITTLE_ENDIAN);
            buffer.putInt(Abi.COMMAND_MAGIC_OFFSET, Abi.COMMAND_MAGIC);
            buffer.putInt(Abi.COMMAND_VERSION_OFFSET, Abi.PROTOCOL_VERSION);
            buffer.putInt(Abi.COMMAND_COUNT_OFFSET, commands.size());
            int offset = Abi.COMMAND_HEADER_BYTES;
            for (Record row : commands) {
                buffer.putInt(offset + Abi.COMMAND_OPERATION_OFFSET, row.op().id);
                buffer.putInt(offset + Abi.COMMAND_INPUT_OFFSET, row.input());
                buffer.putInt(offset + Abi.COMMAND_INPUT_LENGTH_OFFSET, row.inputBytes());
                buffer.putInt(offset + Abi.COMMAND_OUTPUT_OFFSET, row.output());
                buffer.putInt(offset + Abi.COMMAND_OUTPUT_LENGTH_OFFSET, row.outputBytes());
                buffer.putInt(offset + Abi.COMMAND_PARAMETER_OFFSET, row.parameter());
                buffer.putInt(offset + Abi.COMMAND_DEPENDENCY_OFFSET, row.dependency());
                buffer.putInt(offset + Abi.COMMAND_FLAGS_OFFSET, row.parallel() ? Abi.COMMAND_PARALLEL : 0);
                offset += Abi.COMMAND_BYTES;
            }
            return new Batch(buffer.asReadOnlyBuffer());
        }
    }
}
