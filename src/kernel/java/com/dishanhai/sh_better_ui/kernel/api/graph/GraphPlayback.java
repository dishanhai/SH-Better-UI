// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.graph;

import java.util.*;

/** Authored demonstration state. A host must supply real telemetry through a separate channel. */
public final class GraphPlayback {
    public enum Mode { SEQUENCE, CHOICE, PARALLEL, MERGE }
    private final GraphTopology graph;
    private final List<Mode> modes;
    private final LinkedHashSet<Integer> active = new LinkedHashSet<>();
    private final BitSet traversed = new BitSet();
    private final BitSet mergeReceipts = new BitSet();
    private int latestLink = -1;
    private boolean running;
    private boolean started;

    public GraphPlayback(GraphTopology graph, List<Mode> modes) {
        if (graph.size() != modes.size()) throw new IllegalArgumentException("Playback modes do not match topology");
        this.graph = graph;
        this.modes = List.copyOf(modes);
    }

    public void reset() {
        active.clear();
        traversed.clear();
        mergeReceipts.clear();
        latestLink = -1;
        running = false;
        started = false;
    }

    public boolean running() { return running; }
    public void running(boolean value) { running = value; }
    public boolean active(int node) { return active.contains(node); }
    public boolean traversed(int edge) { return traversed.get(edge); }
    public int latestLink() { return latestLink; }

    public OptionalInt nextNode() {
        return active.isEmpty() ? OptionalInt.empty() : OptionalInt.of(active.iterator().next());
    }

    public List<Integer> choices() {
        if (active.isEmpty()) return List.of();
        int node = active.iterator().next();
        var links = graph.outgoing(node);
        return modes.get(node) != Mode.PARALLEL && links.size() > 1 ? links : List.of();
    }

    public boolean step() {
        if (active.isEmpty()) {
            if (started) {
                running = false;
                return false;
            }
            started = true;
            active.addAll(graph.roots());
            return true;
        }
        int current = active.iterator().next();
        if (!choices().isEmpty()) {
            running = false;
            return false;
        }
        active.remove(current);
        for (int edge : graph.outgoing(current)) advance(edge);
        if (active.isEmpty()) running = false;
        return true;
    }

    public boolean choose(int edge) {
        if (!choices().contains(edge)) return false;
        active.remove(graph.links().get(edge).from());
        advance(edge);
        return true;
    }

    private void advance(int edge) {
        latestLink = edge;
        traversed.set(edge);
        int target = graph.links().get(edge).to();
        if (modes.get(target) == Mode.MERGE) {
            mergeReceipts.set(edge);
            for (int required : graph.incoming(target)) {
                if (!graph.feedback(required) && !mergeReceipts.get(required)) return;
            }
            for (int received : graph.incoming(target)) mergeReceipts.clear(received);
        }
        active.add(target);
    }
}
