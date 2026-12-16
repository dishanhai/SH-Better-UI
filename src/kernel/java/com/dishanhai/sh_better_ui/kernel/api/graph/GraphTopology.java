// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.graph;

import java.util.*;

/** Stable indexed topology shared by layout, navigation and authored demonstrations. */
public final class GraphTopology {
    public record Link(int from, int to, boolean bidirectional) {
        public Link(int from, int to) { this(from, to, false); }
    }
    public record Trace(BitSet upstream, BitSet downstream, BitSet cycle, BitSet links) {}

    private final List<Link> links;
    private final List<List<Integer>> incoming;
    private final List<List<Integer>> outgoing;
    private final List<List<Integer>> walkIncoming;
    private final List<List<Integer>> walkOutgoing;
    private final List<Integer> order;
    private final List<Integer> roots;
    private final BitSet feedback;
    private final int[] ranks;

    public GraphTopology(int size, List<Link> links) {
        if (size < 1) throw new IllegalArgumentException("Empty graph");
        this.links = List.copyOf(links);
        var in = adjacency(size);
        var out = adjacency(size);
        for (int i = 0; i < links.size(); i++) {
            var edge = links.get(i);
            Objects.checkIndex(edge.from, size);
            Objects.checkIndex(edge.to, size);
            out.get(edge.from).add(i);
            in.get(edge.to).add(i);
        }
        incoming = in.stream().map(List::copyOf).toList();
        outgoing = out.stream().map(List::copyOf).toList();
        for (int i = 0; i < links.size(); i++) {
            var edge = links.get(i);
            if (!edge.bidirectional || edge.from == edge.to) continue;
            in.get(edge.from).add(i);
            out.get(edge.to).add(i);
        }
        walkIncoming = in.stream().map(List::copyOf).toList();
        walkOutgoing = out.stream().map(List::copyOf).toList();

        // Finish-order traversal on the reverse graph identifies entry components, including isolated cycles.
        var reverseFinish = new ArrayList<Integer>(size);
        finishOrder(incoming, true, reverseFinish, new BitSet());
        int[] component = new int[size];
        Arrays.fill(component, -1);
        var representative = new ArrayList<Integer>();
        var pending = new ArrayDeque<Integer>();
        for (int i = reverseFinish.size() - 1; i >= 0; i--) {
            int root = reverseFinish.get(i);
            if (component[root] >= 0) continue;
            int id = representative.size();
            int first = root;
            component[root] = id;
            pending.add(root);
            while (!pending.isEmpty()) {
                int node = pending.removeLast();
                first = Math.min(first, node);
                for (int edge : outgoing.get(node)) {
                    int next = links.get(edge).to;
                    if (component[next] >= 0) continue;
                    component[next] = id;
                    pending.add(next);
                }
            }
            representative.add(first);
        }
        var externalInput = new BitSet();
        for (var edge : links) {
            if (component[edge.from] != component[edge.to]) externalInput.set(component[edge.to]);
        }
        var entries = new ArrayList<Integer>();
        for (int i = 0; i < representative.size(); i++) {
            if (!externalInput.get(i)) entries.add(representative.get(i));
        }
        entries.sort(null);
        roots = List.copyOf(entries);

        feedback = new BitSet(links.size());
        var finished = new ArrayList<Integer>(size);
        finishOrder(outgoing, false, finished, feedback);
        Collections.reverse(finished);
        order = List.copyOf(finished);
        ranks = new int[size];
        for (int node : order) {
            for (int index : outgoing.get(node)) {
                if (feedback.get(index)) continue;
                int target = links.get(index).to;
                ranks[target] = Math.max(ranks[target], ranks[node] + 1);
            }
        }
    }

    private static List<List<Integer>> adjacency(int count) {
        var result = new ArrayList<List<Integer>>(count);
        for (int i = 0; i < count; i++) result.add(new ArrayList<>());
        return result;
    }

    private void finishOrder(List<List<Integer>> adjacency, boolean reverse, List<Integer> result, BitSet backEdges) {
        int size = adjacency.size();
        var stack = new int[size];
        var cursor = new int[size];
        var state = new byte[size];
        var starts = new ArrayList<Integer>(size);
        if (!reverse) starts.addAll(roots);
        for (int node = 0; node < size; node++) starts.add(node);
        for (int root : starts) {
            if (state[root] != 0) continue;
            int depth = 0;
            stack[0] = root;
            state[root] = 1;
            while (depth >= 0) {
                int node = stack[depth];
                var next = adjacency.get(node);
                if (cursor[node] == next.size()) {
                    state[node] = 2;
                    result.add(node);
                    depth--;
                    continue;
                }
                int edge = next.get(cursor[node]++);
                int target = reverse ? links.get(edge).from : links.get(edge).to;
                if (state[target] == 0) {
                    state[target] = 1;
                    stack[++depth] = target;
                } else if (state[target] == 1) backEdges.set(edge);
            }
        }
    }

    public int size() { return ranks.length; }
    public List<Link> links() { return links; }
    public List<Integer> roots() { return roots; }
    public List<Integer> order() { return order; }
    public List<Integer> outgoing(int node) { return outgoing.get(node); }
    public List<Integer> incoming(int node) { return incoming.get(node); }
    public int rank(int node) { return ranks[node]; }
    public boolean feedback(int edge) { return feedback.get(edge); }

    public BitSet visible(BitSet folded) {
        return walk(roots, false, folded);
    }

    public BitSet ancestors(int node) { return walk(List.of(node), true, new BitSet()); }

    public Trace trace(int node) {
        var up = ancestors(node);
        var down = walk(List.of(node), false, new BitSet());
        var cycle = (BitSet) up.clone();
        cycle.and(down);
        if (cycle.cardinality() == 1 && outgoing.get(node).stream().noneMatch(i -> links.get(i).to == node)) cycle.clear();
        var active = new BitSet();
        for (int i = 0; i < links.size(); i++) {
            var edge = links.get(i);
            if (up.get(edge.from) && up.get(edge.to) || down.get(edge.from) && down.get(edge.to)) active.set(i);
        }
        return new Trace(up, down, cycle, active);
    }

    private BitSet walk(List<Integer> starts, boolean reverse, BitSet stop) {
        var visited = new BitSet();
        var queue = new ArrayDeque<Integer>();
        for (int start : starts) {
            visited.set(start);
            queue.add(start);
        }
        while (!queue.isEmpty()) {
            int node = queue.removeFirst();
            if (stop.get(node)) continue;
            for (int index : (reverse ? walkIncoming : walkOutgoing).get(node)) {
                var edge = links.get(index);
                int next = edge.from == node ? edge.to : edge.from;
                if (visited.get(next)) continue;
                visited.set(next);
                queue.add(next);
            }
        }
        return visited;
    }

    /** One shortest path from any entry, used to reveal a result through folded branches. */
    public List<Integer> entryPath(int target) {
        var queue = new ArrayDeque<Integer>();
        var parent = new int[size()];
        Arrays.fill(parent, -2);
        for (int root : roots) {
            queue.add(root);
            parent[root] = -1;
        }
        while (!queue.isEmpty()) {
            int node = queue.removeFirst();
            if (node == target) {
                var result = new ArrayList<Integer>();
                for (int at = node; at >= 0; at = parent[at]) result.add(at);
                Collections.reverse(result);
                return List.copyOf(result);
            }
            for (int i : walkOutgoing.get(node)) {
                var edge = links.get(i);
                int next = edge.from == node ? edge.to : edge.from;
                if (parent[next] != -2) continue;
                parent[next] = node;
                queue.add(next);
            }
        }
        return List.of();
    }
}
