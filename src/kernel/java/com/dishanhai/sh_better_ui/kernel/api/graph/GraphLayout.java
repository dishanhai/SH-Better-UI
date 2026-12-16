// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.graph;

import java.util.*;
import static com.dishanhai.sh_better_ui.kernel.api.graph.GraphGeometry.*;

/** Arranges measured nodes. Font measurement and persistent document data are supplied by the consumer. */
public final class GraphLayout {
    public enum Mode { LAYERED, VERTICAL, TREE, RADIAL, GRID, SWIMLANE, GROUPED, MANUAL }
    public record Node(double width, double height, String group, Point position) {
        public Node {
            if (!(width > 0 && height > 0 && Double.isFinite(width) && Double.isFinite(height))) {
                throw new IllegalArgumentException("Invalid measured node size");
            }
            group = Objects.requireNonNullElse(group, "");
        }
        public Node(double width, double height) { this(width, height, "", null); }
    }
    public record Result(List<Box> nodes, Box bounds, Index index) {}

    private GraphLayout() {}

    public static Result arrange(GraphTopology graph, List<Node> nodes, Mode mode) {
        return arrange(graph, nodes, mode, Map.of());
    }

    /** Previously occupied positions are supplied by stable node identity from the caller. */
    public static Result arrange(GraphTopology graph, List<Node> nodes, Mode mode, Map<Integer, Point> retained) {
        if (nodes.size() != graph.size()) throw new IllegalArgumentException("Node measurements do not match topology");
        var boxes = new Box[graph.size()];
        var layers = layers(graph);
        switch (mode) {
            case LAYERED, VERTICAL, TREE -> layered(graph, nodes, layers, boxes, mode == Mode.VERTICAL, mode == Mode.TREE);
            case RADIAL -> radial(nodes, layers, boxes);
            case GRID, MANUAL -> grid(nodes, boxes, java.util.stream.IntStream.range(0, nodes.size()).boxed().toList(), 0);
            case GROUPED, SWIMLANE -> grouped(graph, nodes, boxes, mode == Mode.SWIMLANE);
        }
        if (mode == Mode.MANUAL || !retained.isEmpty()) {
            var placed = new ArrayList<Box>();
            var fixed = new BitSet();
            for (int i = 0; i < boxes.length; i++) {
                Node node = nodes.get(i);
                Point at = mode == Mode.MANUAL && node.position != null ? node.position : retained.get(i);
                if (at == null) continue;
                Box candidate = Box.around(at, node.width, node.height);
                if (placed.stream().anyMatch(candidate.inflate(12)::intersects)) continue;
                boxes[i] = candidate;
                placed.add(candidate);
                fixed.set(i);
            }
            for (int i = 0; i < boxes.length; i++) {
                if (fixed.get(i)) continue;
                Box candidate = boxes[i];
                for (int j = 0; j < placed.size(); j++) {
                    Box obstacle = placed.get(j);
                    if (!candidate.inflate(12).intersects(obstacle)) continue;
                    double shift = obstacle.bottom() - candidate.top() + 30;
                    candidate = new Box(candidate.left(), candidate.top() + shift, candidate.right(), candidate.bottom() + shift);
                    j = -1;
                }
                boxes[i] = candidate;
                placed.add(candidate);
            }
        }
        var result = List.of(boxes);
        return new Result(result, result.stream().reduce(Box::union).orElseThrow(), new Index(result));
    }

    private static List<List<Integer>> layers(GraphTopology graph) {
        var layers = new ArrayList<List<Integer>>();
        for (int node = 0; node < graph.size(); node++) {
            int rank = graph.rank(node);
            while (layers.size() <= rank) layers.add(new ArrayList<>());
            layers.get(rank).add(node);
        }
        int[] slots = new int[graph.size()];
        for (var layer : layers) rankSlots(layer, slots);
        var scores = new double[graph.size()];
        for (int pass = 0; pass < 4; pass++) {
            boolean forward = pass % 2 == 0;
            for (int r = 0; r < layers.size(); r++) {
                var layer = layers.get(forward ? r : layers.size() - r - 1);
                for (int node : layer) {
                    int sum = 0, count = 0;
                    for (int index : forward ? graph.incoming(node) : graph.outgoing(node)) {
                        if (graph.feedback(index)) continue;
                        var edge = graph.links().get(index);
                        sum += slots[forward ? edge.from() : edge.to()];
                        count++;
                    }
                    scores[node] = count == 0 ? slots[node] : (double) sum / count;
                }
                layer.sort(Comparator.comparingDouble(node -> scores[node]));
                rankSlots(layer, slots);
            }
        }
        return layers;
    }

    private static void rankSlots(List<Integer> layer, int[] slots) {
        for (int i = 0; i < layer.size(); i++) slots[layer.get(i)] = i;
    }

    private static void layered(GraphTopology graph, List<Node> nodes, List<List<Integer>> layers,
                                Box[] boxes, boolean vertical, boolean tree) {
        double primary = 0;
        double[] secondary = new double[nodes.size()];
        for (int r = 0; r < layers.size(); r++) {
            var layer = layers.get(r);
            double max = 0, span = 0;
            for (int i : layer) {
                var node = nodes.get(i);
                max = Math.max(max, vertical ? node.height : node.width);
                span += (vertical ? node.width : node.height) + 40;
            }
            double offset = -(span - 40) / 2;
            if (tree && r > 0) {
                double total = 0;
                int parents = 0;
                for (int i : layer) for (int e : graph.incoming(i)) {
                    int parent = graph.links().get(e).from();
                    if (graph.rank(parent) >= r) continue;
                    total += secondary[parent];
                    parents++;
                }
                if (parents > 0) offset += total / parents;
            }
            for (int i : layer) {
                var node = nodes.get(i);
                double length = vertical ? node.width : node.height;
                double cross = offset + length / 2;
                double along = primary + max / 2;
                secondary[i] = cross;
                boxes[i] = Box.around(vertical ? new Point(cross, along) : new Point(along, cross), node.width, node.height);
                offset += length + 40;
            }
            primary += max + 68;
        }
    }

    private static void radial(List<Node> nodes, List<List<Integer>> layers, Box[] boxes) {
        double radius = 0, previousHalf = 0;
        for (var ring : layers) {
            double half = ring.stream().map(nodes::get).mapToDouble(n -> Math.hypot(n.width, n.height) / 2).max().orElse(0);
            if (radius != 0 || previousHalf != 0) radius += previousHalf + half + 42;
            if (ring.size() > 1) radius = Math.max(radius, (half + 20) / Math.sin(Math.PI / ring.size()));
            for (int i = 0; i < ring.size(); i++) {
                int index = ring.get(i);
                Node node = nodes.get(index);
                double angle = 2 * Math.PI * i / ring.size() - Math.PI / 2;
                Point center = ring.size() == 1 ? new Point(radius, 0) : new Point(radius * Math.cos(angle), radius * Math.sin(angle));
                boxes[index] = Box.around(center, node.width, node.height);
            }
            previousHalf = half;
        }
    }

    private static double grid(List<Node> nodes, Box[] boxes, List<Integer> indices, double top) {
        int columns = (int) Math.ceil(Math.sqrt(indices.size()));
        double[] widths = new double[columns];
        for (int i = 0; i < indices.size(); i++) widths[i % columns] = Math.max(widths[i % columns], nodes.get(indices.get(i)).width);
        for (int row = 0; row < indices.size(); row += columns) {
            int end = Math.min(indices.size(), row + columns);
            double height = 0;
            for (int i = row; i < end; i++) height = Math.max(height, nodes.get(indices.get(i)).height);
            double x = 0;
            for (int i = row; i < end; i++) {
                int index = indices.get(i);
                Node node = nodes.get(index);
                boxes[index] = Box.around(new Point(x + widths[i - row] / 2, top + height / 2), node.width, node.height);
                x += widths[i - row] + 56;
            }
            top += height + 46;
        }
        return top;
    }

    private static void grouped(GraphTopology graph, List<Node> nodes, Box[] boxes, boolean lanes) {
        var groups = new LinkedHashMap<String, List<Integer>>();
        for (int i = 0; i < nodes.size(); i++) groups.computeIfAbsent(nodes.get(i).group, key -> new ArrayList<>()).add(i);
        double top = 0;
        if (lanes) {
            var aligned = new Box[nodes.size()];
            layered(graph, nodes, layers(graph), aligned, false, false);
            for (var group : groups.values()) {
                double height = 0;
                for (int i : group) {
                    Node node = nodes.get(i);
                    boxes[i] = Box.around(new Point(aligned[i].center().x(), top + height + node.height / 2), node.width, node.height);
                    height += node.height + 36;
                }
                top += height + 36;
            }
            return;
        }
        for (var group : groups.values()) top = grid(nodes, boxes, group, top) + 38;
    }
}
