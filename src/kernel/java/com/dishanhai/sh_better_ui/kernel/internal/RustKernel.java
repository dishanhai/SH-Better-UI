// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.internal;

import com.dylibso.chicory.runtime.ExportFunction;
import com.dylibso.chicory.runtime.Instance;
import com.dylibso.chicory.wasm.Parser;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.ref.Cleaner;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;

/** Hosts the packaged Rust kernel. Its exports operate on Wasm-owned memory without Java callbacks. */
final class RustKernel {
    private static final Instance INSTANCE = load();
    private static final Map<String, ExportFunction> EXPORTS = new HashMap<>();
    private static final Cleaner CLEANER = Cleaner.create();
    // Calls do not reenter Java. Most frame batches fit one reusable 16 KiB allocation.
    private static final int SCRATCH_WORDS = 4096;
    private static final int SCRATCH = (int) call("uuk_alloc", SCRATCH_WORDS);

    private RustKernel() {}

    private static Instance load() {
        try (var stream = RustKernel.class.getResourceAsStream("uuk_core.wasm")) {
            if (stream == null) throw new IllegalStateException("Missing bundled UUK Rust kernel");
            var instance = Instance.builder(Parser.parse(stream)).withMachineFactory(UukWasmMachine::new).build();
            if (instance.export("uuk_abi").apply()[0] != 1) {
                throw new IllegalStateException("Incompatible UUK Rust kernel ABI");
            }
            return instance;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    // A Chicory instance owns mutable linear memory and module state. Keep each
    // complete invocation (including buffer transfer) atomic across owner/background threads.
    static synchronized long call(String name, long... args) {
        return EXPORTS.computeIfAbsent(name, INSTANCE::export).apply(args)[0];
    }

    // Capture only the scalar handle so the cleanup action cannot retain its owner.
    static Cleaner.Cleanable own(Object owner, String destructor, int handle) {
        return CLEANER.register(owner, () -> call(destructor, handle));
    }

    static synchronized long[] scopeClosure(int tree, long root) {
        int pointer = (int) call("scope_closure", tree, root);
        var memory = INSTANCE.memory();
        long[] generations = new long[Math.toIntExact(memory.readLong(pointer))];
        for (int i = 0; i < generations.length; i++) generations[i] = memory.readLong(pointer + (i + 1) * 8);
        return generations;
    }

    /** Materialize immutable Rust rules once. Frame-time checks stay simple table lookups. */
    static <F extends Enum<F>, T extends Enum<T>> Map<F, EnumSet<T>> rules(
            String name, Class<F> from, Class<T> to) {
        var table = new EnumMap<F, EnumSet<T>>(from);
        for (var source : from.getEnumConstants()) {
            var allowed = EnumSet.noneOf(to);
            long mask = call(name, source.ordinal());
            for (var target : to.getEnumConstants()) {
                if ((mask & (1L << target.ordinal())) != 0) allowed.add(target);
            }
            table.put(source, allowed);
        }
        return table;
    }

    static synchronized int buffer(String name, int[] words) {
        boolean temporary = words.length > SCRATCH_WORDS;
        int pointer = temporary ? (int) call("uuk_alloc", words.length) : SCRATCH;
        var memory = INSTANCE.memory();
        try {
            for (int i = 0; i < words.length; i++) memory.writeI32(pointer + 4 * i, words[i]);
            int result = (int) call(name, pointer, words.length);
            for (int i = 0; i < words.length; i++) words[i] = memory.readInt(pointer + 4 * i);
            return result;
        } finally {
            if (temporary) EXPORTS.computeIfAbsent("uuk_free", INSTANCE::export).apply(pointer, words.length);
        }
    }

    static void putLong(int[] words, int offset, long value) {
        words[offset] = (int) value;
        words[offset + 1] = (int) (value >>> 32);
    }

    static long getLong(int[] words, int offset) {
        return Integer.toUnsignedLong(words[offset]) | ((long) words[offset + 1] << 32);
    }
}
