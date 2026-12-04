// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.graph;

import java.util.*;
import static com.dishanhai.sh_better_ui.kernel.api.graph.GraphGeometry.*;

/** Computes and caches routes, exact port contacts and globally placed edge captions. */
public final class GraphRouting {
    public enum Side {
        AUTO(0, 0), LEFT(-1, 0), RIGHT(1, 0), TOP(0, -1), BOTTOM(0, 1);
        final int x, y;
        Side(int x, int y) { this.x = x; this.y = y; }
    }
    public enum Style { STRAIGHT, ORTHOGONAL, ROUNDED, BEZIER }
    public record Port(Side side, double offset) {
        public Port {
            Objects.requireNonNull(side);
            if (!Double.isFinite(offset) || offset < 0 || offset > 1) throw new IllegalArgumentException("Invalid port offset");
        }
        public static Port automatic() { return new Port(Side.AUTO, .5); }
    }
    public record Edge(Port source, Port target, Style style, double labelWidth, double labelHeight) {
        public Edge {
            Objects.requireNonNull(source);
            Objects.requireNonNull(target);
            Objects.requireNonNull(style);
            if (!(labelWidth >= 0 && labelHeight >= 0 && Double.isFinite(labelWidth) && Double.isFinite(labelHeight))) {
                throw new IllegalArgumentException("Invalid edge label size");
            }
        }
    }
    public record Route(List<Point> points, Box bounds, Box label, Point labelAnchor) {}
    public record Result(List<Route> routes, Box bounds, Index index) {}
    private record Attachment(int edge, boolean source, double order, Port port) {}
    private record PortKey(int node, Side side) {}
    private record Contact(Point point, Point lead, Side side) {}
    private record Candidate(Point anchor, Box box, Point end) {
        Candidate(Point anchor, Box box) {
            this(anchor, box, new Point(Math.max(box.left(), Math.min(box.right(), anchor.x())),
                    Math.max(box.top(), Math.min(box.bottom(), anchor.y()))));
        }
    }
    private record Search(long key, double distance, double priority) {}
    private record Step(double distance, long parent) {}

    private static final double CLEARANCE = 3;
    private static final double LEAD = 9;

    private GraphRouting() {}

    public static Result route(GraphTopology graph, GraphLayout.Result layout, List<Edge> edges, GraphLayout.Mode mode) {
        if (graph.links().size() != edges.size()) throw new IllegalArgumentException("Route settings do not match topology");
        var nodes = layout.nodes();
        var obstacles = nodes.stream().map(box -> box.inflate(CLEARANCE)).toList();
        var index = new Index(obstacles);
        var attached = new LinkedHashMap<PortKey, List<Attachment>>();
        var source = new Contact[edges.size()];
        var target = new Contact[edges.size()];
        for (int i = 0; i < edges.size(); i++) {
            var link = graph.links().get(i);
            var edge = edges.get(i);
            var a = nodes.get(link.from()).center();
            var b = nodes.get(link.to()).center();
            Side start;
            Side end;
            if (link.from() == link.to()) {
                start = Side.RIGHT;
                end = Side.TOP;
            } else if (graph.feedback(i)) {
                start = end = mode == GraphLayout.Mode.VERTICAL ? Side.LEFT : Side.TOP;
            } else if (mode == GraphLayout.Mode.LAYERED || mode == GraphLayout.Mode.TREE || mode == GraphLayout.Mode.SWIMLANE) {
                start = Side.RIGHT;
                end = Side.LEFT;
            } else if (mode == GraphLayout.Mode.VERTICAL) {
                start = Side.BOTTOM;
                end = Side.TOP;
            } else {
                start = facing(a, b);
                end = facing(b, a);
            }
            attach(attached, link.from(), start, edge.source, b, i, true);
            attach(attached, link.to(), end, edge.target, a, i, false);
        }
        for (var slot : attached.entrySet()) {
            var attachedEdges = slot.getValue();
            attachedEdges.sort(Comparator.comparingDouble(Attachment::order)
                    .thenComparingInt(Attachment::edge).thenComparing(Attachment::source));
            Box box = nodes.get(slot.getKey().node);
            Side side = slot.getKey().side;
            for (int i = 0; i < attachedEdges.size(); i++) {
                var attachment = attachedEdges.get(i);
                double offset = attachment.port.side == Side.AUTO
                        ? .14 + .72 * (i + 1) / (attachedEdges.size() + 1) : attachment.port.offset;
                double x = side.x == 0 ? box.left() + box.width() * offset : (side.x < 0 ? box.left() : box.right());
                double y = side.y == 0 ? box.top() + box.height() * offset : (side.y < 0 ? box.top() : box.bottom());
                (attachment.source ? source : target)[attachment.edge] =
                        new Contact(new Point(x, y), new Point(x + LEAD * side.x, y + LEAD * side.y), side);
            }
        }
        var paths = new ArrayList<List<Point>>(edges.size());
        var skeletons = new ArrayList<List<Point>>(edges.size());
        for (int i = 0; i < edges.size(); i++) {
            var edge = edges.get(i);
            var link = graph.links().get(i);
            Contact a = source[i], b = target[i];
            var path = new ArrayList<Point>();
            path.add(a.point);
            if (edge.style == Style.STRAIGHT && link.from() != link.to()
                    && pointsOut(a, b.point) && pointsOut(b, a.point)
                    && clear(a.point, b.point, obstacles, index, link.from(), link.to())) {
                path.add(b.point);
            } else {
                path.addAll(middle(a, b, obstacles, index, layout.bounds(), graph.feedback(i)));
                path.add(b.point);
            }
            var simplified = simplify(path);
            skeletons.add(simplified);
            if (edge.style == Style.ROUNDED || edge.style == Style.BEZIER) {
                var curved = rounded(simplified, edge.style == Style.BEZIER ? 18 : 7, obstacles, index);
                paths.add(curved);
            } else paths.add(simplified);
        }
        return placeLabels(layout, edges, index, paths, skeletons);
    }

    private static Side facing(Point a, Point b) {
        double dx = b.x() - a.x(), dy = b.y() - a.y();
        return Math.abs(dx) >= Math.abs(dy) ? (dx >= 0 ? Side.RIGHT : Side.LEFT) : (dy >= 0 ? Side.BOTTOM : Side.TOP);
    }

    private static boolean pointsOut(Contact a, Point b) {
        return (b.x() - a.point.x()) * a.side.x + (b.y() - a.point.y()) * a.side.y > 0;
    }

    private static void attach(Map<PortKey, List<Attachment>> ports, int node, Side automatic, Port authored,
                               Point opposite, int edge, boolean source) {
        Side side = authored.side == Side.AUTO ? automatic : authored.side;
        ports.computeIfAbsent(new PortKey(node, side), key -> new ArrayList<>())
                .add(new Attachment(edge, source, side.x == 0 ? opposite.x() : opposite.y(), authored));
    }

    private static boolean clear(Point a, Point b, List<Box> obstacles, Index index, int exceptA, int exceptB) {
        return !index.any(Box.segment(a, b), i -> i != exceptA && i != exceptB && obstacles.get(i).touches(a, b));
    }

    private static List<Point> middle(Contact a, Contact b, List<Box> obstacles, Index index, Box bounds, boolean feedback) {
        Point s = a.lead, t = b.lead;
        if (s.equals(t) && !a.point.equals(b.point)) return List.of(s);
        if (s.equals(t)) {
            for (int sign : new int[] {1, -1}) {
                var out = new Point(s.x() + a.side.x * 5, s.y() + a.side.y * 5);
                var across = new Point(s.x() + a.side.y * 12 * sign, s.y() + a.side.x * 12 * sign);
                var corner = new Point(out.x() + across.x() - s.x(), out.y() + across.y() - s.y());
                var loop = List.of(s, out, corner, across, s);
                if (valid(loop, a, b, obstacles, index)) return loop;
            }
        }
        double mx = (s.x() + t.x()) / 2, my = (s.y() + t.y()) / 2;
        var candidates = new ArrayList<List<Point>>();
        if (!feedback) {
            if (s.x() == t.x() || s.y() == t.y()) candidates.add(List.of(s, t));
            candidates.add(List.of(s, new Point(mx, s.y()), new Point(mx, t.y()), t));
            candidates.add(List.of(s, new Point(s.x(), my), new Point(t.x(), my), t));
            candidates.add(List.of(s, new Point(s.x(), t.y()), t));
            candidates.add(List.of(s, new Point(t.x(), s.y()), t));
        }
        double top = feedback ? Math.min(s.y(), t.y()) - 18 : bounds.top() - 14;
        double left = feedback ? Math.min(s.x(), t.x()) - 18 : bounds.left() - 14;
        candidates.add(List.of(s, new Point(s.x(), top), new Point(t.x(), top), t));
        candidates.add(List.of(s, new Point(left, s.y()), new Point(left, t.y()), t));
        for (var candidate : candidates) {
            if (valid(candidate, a, b, obstacles, index)) return candidate;
        }
        var local = new ArrayList<Box>();
        index.visit(Box.segment(s, t).inflate(100), i -> local.add(obstacles.get(i)));
        var nearby = search(a, b, local, obstacles, index);
        if (nearby != null) return nearby;
        double bottom = bounds.bottom() + 14, right = bounds.right() + 14;
        var aroundBottom = List.of(s, new Point(s.x(), bottom), new Point(t.x(), bottom), t);
        if (valid(aroundBottom, a, b, obstacles, index)) return aroundBottom;
        var aroundRight = List.of(s, new Point(right, s.y()), new Point(right, t.y()), t);
        if (valid(aroundRight, a, b, obstacles, index)) return aroundRight;
        var route = search(a, b, obstacles, obstacles, index);
        if (route == null) throw new IllegalArgumentException("Ports do not admit an obstacle-free route");
        return route;
    }

    private static boolean valid(List<Point> points, Contact a, Contact b, List<Box> obstacles, Index index) {
        Point first = null, last = null;
        for (int i = 1; i < points.size(); i++) {
            var u = points.get(i - 1);
            var v = points.get(i);
            if (u.equals(v)) continue;
            if (first == null) first = v;
            last = u;
            if (!clear(u, v, obstacles, index, -1, -1)) return false;
        }
        return first != null && !reverses(a, first) && !reverses(b, last);
    }

    private static boolean reverses(Contact at, Point next) {
        return (next.x() - at.lead.x()) * at.side.x + (next.y() - at.lead.y()) * at.side.y < 0;
    }

    // A lazy rectilinear visibility grid is only explored when short candidates are obstructed.
    private static List<Point> search(Contact a, Contact b, List<Box> guides, List<Box> obstacles, Index index) {
        var x = new TreeSet<Double>();
        var y = new TreeSet<Double>();
        x.add(a.lead.x()); x.add(b.lead.x());
        y.add(a.lead.y()); y.add(b.lead.y());
        for (Box obstacle : guides) {
            x.add(obstacle.left() - 1); x.add(obstacle.right() + 1);
            y.add(obstacle.top() - 1); y.add(obstacle.bottom() + 1);
        }
        double[] xs = x.stream().mapToDouble(Double::doubleValue).toArray();
        double[] ys = y.stream().mapToDouble(Double::doubleValue).toArray();
        int width = xs.length;
        long start = (long) Arrays.binarySearch(ys, a.lead.y()) * width + Arrays.binarySearch(xs, a.lead.x());
        long end = (long) Arrays.binarySearch(ys, b.lead.y()) * width + Arrays.binarySearch(xs, b.lead.x());
        var steps = new HashMap<Long, Step>();
        var frontier = new PriorityQueue<Search>(Comparator.comparingDouble(Search::priority).thenComparingLong(Search::key));
        steps.put(start, new Step(0, -1));
        frontier.add(new Search(start, 0, 0));
        int[] dx = {1, -1, 0, 0}, dy = {0, 0, 1, -1};
        while (!frontier.isEmpty()) {
            var state = frontier.remove();
            if (steps.get(state.key).distance != state.distance) continue;
            if (state.key == end && start != end) {
                var route = new ArrayList<Point>();
                for (long key = end; key >= 0; key = steps.get(key).parent) {
                    route.add(new Point(xs[(int) (key % width)], ys[(int) (key / width)]));
                }
                Collections.reverse(route);
                return route;
            }
            int i = (int) (state.key % width), j = (int) (state.key / width);
            var from = new Point(xs[i], ys[j]);
            for (int direction = 0; direction < 4; direction++) {
                int ni = i + dx[direction], nj = j + dy[direction];
                if (ni < 0 || nj < 0 || ni >= width || nj >= ys.length) continue;
                long key = (long) nj * width + ni;
                var to = new Point(xs[ni], ys[nj]);
                if (state.key == start && reverses(a, to) || key == end && reverses(b, from)) continue;
                if (!clear(from, to, obstacles, index, -1, -1)) continue;
                double distance = state.distance + from.distance(to);
                var old = steps.get(key);
                if (old != null && old.distance <= distance) continue;
                steps.put(key, new Step(distance, state.key));
                frontier.add(new Search(key, distance, distance + Math.abs(to.x() - b.lead.x()) + Math.abs(to.y() - b.lead.y())));
            }
        }
        return null;
    }

    private static List<Point> simplify(List<Point> points) {
        var result = new ArrayList<Point>(points.size());
        for (Point next : points) {
            int n = result.size();
            if (n > 0 && result.get(n - 1).equals(next)) continue;
            if (n > 1) {
                var a = result.get(n - 2);
                var b = result.get(n - 1);
                if (a.x() == b.x() && b.x() == next.x() && (b.y() - a.y()) * (next.y() - b.y()) > 0
                        || a.y() == b.y() && b.y() == next.y() && (b.x() - a.x()) * (next.x() - b.x()) > 0) result.remove(n - 1);
            }
            result.add(next);
        }
        return List.copyOf(result);
    }

    private static List<Point> rounded(List<Point> points, double radius, List<Box> obstacles, Index index) {
        var result = new ArrayList<Point>();
        result.add(points.get(0));
        for (int i = 1; i < points.size() - 1; i++) {
            var previous = points.get(i - 1);
            var center = points.get(i);
            var next = points.get(i + 1);
            double inset = Math.min(radius, Math.min(previous.distance(center), center.distance(next)) * .38);
            var start = center.interpolate(previous, inset / center.distance(previous));
            var end = center.interpolate(next, inset / center.distance(next));
            var curve = new ArrayList<Point>();
            curve.add(start);
            boolean safe = true;
            for (int step = 1; step <= 4; step++) {
                double t = step / 4.0;
                var point = start.interpolate(center, t).interpolate(center.interpolate(end, t), t);
                safe &= clear(curve.get(curve.size() - 1), point, obstacles, index, -1, -1);
                curve.add(point);
            }
            if (safe) result.addAll(curve);
            else result.add(center);
        }
        result.add(points.get(points.size() - 1));
        return List.copyOf(result);
    }

    private static Result placeLabels(GraphLayout.Result layout, List<Edge> edges, Index nodeIndex,
                                      List<List<Point>> paths, List<List<Point>> skeletons) {
        var pathBoxes = paths.stream().map(path -> path.stream().map(p -> Box.segment(p, p)).reduce(Box::union).orElseThrow()).toList();
        var pathIndex = new Index(pathBoxes);
        var routes = new ArrayList<Route>(edges.size());
        var occupied = new ArrayList<Candidate>();
        var boxes = new ArrayList<Box>();
        Box bounds = layout.bounds();
        for (int i = 0; i < edges.size(); i++) {
            Edge edge = edges.get(i);
            Candidate label = edge.labelWidth == 0 || edge.labelHeight == 0 ? null
                    : caption(i, edge, skeletons.get(i), layout.bounds(), nodeIndex, pathIndex, paths, occupied);
            Box area = pathBoxes.get(i);
            if (label != null) {
                occupied.add(label);
                area = area.union(label.box).union(Box.segment(label.anchor, label.anchor));
            }
            boxes.add(area.inflate(4));
            bounds = bounds.union(area);
            routes.add(new Route(paths.get(i), area, label == null ? null : label.box, label == null ? null : label.anchor));
        }
        return new Result(List.copyOf(routes), bounds, new Index(boxes));
    }

    private static Candidate caption(int edgeIndex, Edge edge, List<Point> route, Box bounds, Index nodes, Index pathIndex,
                                     List<List<Point>> paths, List<Candidate> used) {
        Candidate fallback = null;
        for (int i = 1; i < route.size(); i++) {
            var a = route.get(i - 1);
            var b = route.get(i);
            if (a.distance(b) < 14) continue;
            boolean horizontal = Math.abs(a.x() - b.x()) >= Math.abs(a.y() - b.y());
            for (double fraction : new double[] {.52, .25, .77, .96, .04}) {
                var anchor = a.interpolate(b, fraction);
                for (int sign : new int[] {-1, 1}) {
                    double x = horizontal ? 0 : sign * (edge.labelWidth / 2 + 5);
                    double y = horizontal ? sign * (edge.labelHeight / 2 + 5) : 0;
                    var label = Box.around(new Point(anchor.x() + x, anchor.y() + y), edge.labelWidth, edge.labelHeight);
                    if (occupied(label, nodes, used)) continue;
                    var candidate = new Candidate(anchor, label);
                    if (used.stream().anyMatch(other -> other.box.touches(anchor, candidate.end))) continue;
                    if (!pathIndex.any(label, id -> id != edgeIndex && crosses(label, paths.get(id)))) return candidate;
                    if (fallback == null) fallback = candidate;
                }
            }
        }
        if (fallback != null) return fallback;
        var anchor = route.get(route.size() / 2);
        double y = bounds.top() - edge.labelHeight / 2 - 16;
        while (true) {
            var label = Box.around(new Point(anchor.x(), y), edge.labelWidth, edge.labelHeight);
            if (!occupied(label, nodes, used)) return new Candidate(anchor, label);
            y -= edge.labelHeight + 8;
        }
    }

    private static boolean crosses(Box box, List<Point> path) {
        for (int i = 1; i < path.size(); i++) if (box.touches(path.get(i - 1), path.get(i))) return true;
        return false;
    }

    private static boolean occupied(Box label, Index nodes, List<Candidate> used) {
        var padded = label.inflate(3);
        return nodes.any(padded, ignored -> true) || used.stream().anyMatch(other ->
                padded.intersects(other.box) || padded.touches(other.anchor, other.end));
    }
}
