// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.graph;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import static com.dishanhai.sh_better_ui.kernel.api.graph.GraphRouting.Side;

/** Node types describe presentation and attachment preferences, independent of live state. */
public final class GraphNodeTypes {
    public enum Shape { CAPSULE, CARD, CUT_CORNERS, DOUBLE, NOTE }
    public enum Action { INSPECT, CHOOSE, OPEN_REFERENCE }
    public record Type(String id, String marker, Shape shape, int rgb, Side input, Side output, Action action) {
        public Type {
            Objects.requireNonNull(id);
            Objects.requireNonNull(marker);
            Objects.requireNonNull(shape);
            Objects.requireNonNull(input);
            Objects.requireNonNull(output);
            Objects.requireNonNull(action);
            if (!id.matches("[a-z][a-z0-9_:.\\-]{0,79}") || marker.isBlank()) throw new IllegalArgumentException("Invalid node type");
        }
    }
    private static final Map<String, Type> TYPES = new ConcurrentHashMap<>();

    static {
        define("start", "▶", Shape.CAPSULE, 0x86dac5, Action.INSPECT);
        define("end", "■", Shape.CAPSULE, 0x86dac5, Action.INSPECT);
        define("process", "•", Shape.CARD, 0x83b6d6, Action.INSPECT);
        define("decision", "?", Shape.CUT_CORNERS, 0xf1be73, Action.CHOOSE);
        define("execution", "↻", Shape.DOUBLE, 0x86dac5, Action.INSPECT);
        define("waiting", "Ⅱ", Shape.CUT_CORNERS, 0xe2ba87, Action.INSPECT);
        define("input", "↓", Shape.CARD, 0x86c5ee, Action.INSPECT);
        define("output", "↑", Shape.CARD, 0x91dfae, Action.INSPECT);
        define("error", "!", Shape.CUT_CORNERS, 0xf39797, Action.INSPECT);
        define("subgraph", "+", Shape.DOUBLE, 0xabb4f5, Action.OPEN_REFERENCE);
        define("parallel", "∥", Shape.DOUBLE, 0xb5c7f7, Action.INSPECT);
        define("merge", "⊕", Shape.DOUBLE, 0x9fc4de, Action.INSPECT);
        define("reference", "↗", Shape.CARD, 0xaeb8f0, Action.OPEN_REFERENCE);
        define("annotation", "≡", Shape.NOTE, 0xb4bed0, Action.INSPECT);
    }

    private GraphNodeTypes() {}
    private static void define(String id, String marker, Shape shape, int rgb, Action action) {
        register(new Type(id, marker, shape, rgb, Side.AUTO, Side.AUTO, action));
    }
    public static void register(Type type) {
        if (TYPES.putIfAbsent(type.id, type) != null) throw new IllegalArgumentException("Graph node type already exists: " + type.id);
    }
    public static Type type(String id) { return TYPES.getOrDefault(id.toLowerCase(Locale.ROOT), TYPES.get("process")); }
}
