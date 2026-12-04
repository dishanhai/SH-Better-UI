// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.graph;

import java.util.*;
import java.util.function.IntConsumer;

/** Geometry in unscaled graph coordinates. */
public final class GraphGeometry {
    private GraphGeometry() {}

    public record Point(double x, double y) {
        public Point {
            if (!Double.isFinite(x) || !Double.isFinite(y)) throw new IllegalArgumentException("Non-finite point");
        }
        public double distance(Point other) { return Math.hypot(x - other.x, y - other.y); }
        public Point interpolate(Point other, double fraction) {
            return new Point(x + (other.x - x) * fraction, y + (other.y - y) * fraction);
        }
    }

    public record Box(double left, double top, double right, double bottom) {
        public Box {
            if (!Double.isFinite(left) || !Double.isFinite(top) || !Double.isFinite(right)
                    || !Double.isFinite(bottom) || left > right || top > bottom) {
                throw new IllegalArgumentException("Invalid graph bounds");
            }
        }
        public static Box around(Point center, double width, double height) {
            return new Box(center.x - width / 2, center.y - height / 2, center.x + width / 2, center.y + height / 2);
        }
        public static Box segment(Point a, Point b) {
            return new Box(Math.min(a.x, b.x), Math.min(a.y, b.y), Math.max(a.x, b.x), Math.max(a.y, b.y));
        }
        public double width() { return right - left; }
        public double height() { return bottom - top; }
        public Point center() { return new Point((left + right) / 2, (top + bottom) / 2); }
        public Box inflate(double amount) { return new Box(left - amount, top - amount, right + amount, bottom + amount); }
        public boolean contains(double x, double y) { return x >= left && x <= right && y >= top && y <= bottom; }
        public boolean intersects(Box other) {
            return left <= other.right && right >= other.left && top <= other.bottom && bottom >= other.top;
        }
        public Box union(Box b) {
            return new Box(Math.min(left, b.left), Math.min(top, b.top), Math.max(right, b.right), Math.max(bottom, b.bottom));
        }

        /** Slab intersection, including diagonals and boundary contacts. */
        public boolean touches(Point a, Point b) {
            double dx = b.x - a.x, dy = b.y - a.y;
            if (dx == 0 && (a.x < left || a.x > right) || dy == 0 && (a.y < top || a.y > bottom)) return false;
            double x1 = dx == 0 ? Double.NEGATIVE_INFINITY : (left - a.x) / dx;
            double x2 = dx == 0 ? Double.POSITIVE_INFINITY : (right - a.x) / dx;
            double y1 = dy == 0 ? Double.NEGATIVE_INFINITY : (top - a.y) / dy;
            double y2 = dy == 0 ? Double.POSITIVE_INFINITY : (bottom - a.y) / dy;
            return Math.max(0, Math.max(Math.min(x1, x2), Math.min(y1, y2)))
                    <= Math.min(1, Math.min(Math.max(x1, x2), Math.max(y1, y2)));
        }
    }

    /** Immutable bounding volume hierarchy for point picking, obstacle checks and viewport queries. */
    public static final class Index {
        private record Branch(Box bounds, Branch left, Branch right, int from, int to) {}
        private final List<Box> boxes;
        private final Integer[] order;
        private final Branch root;

        public Index(List<Box> boxes) {
            this.boxes = List.copyOf(boxes);
            order = new Integer[boxes.size()];
            Arrays.setAll(order, i -> i);
            root = order.length == 0 ? null : build(0, order.length);
        }

        private Branch build(int from, int to) {
            Box bounds = boxes.get(order[from]);
            for (int i = from + 1; i < to; i++) bounds = bounds.union(boxes.get(order[i]));
            if (to - from <= 8) return new Branch(bounds, null, null, from, to);
            boolean horizontal = bounds.width() >= bounds.height();
            Arrays.sort(order, from, to, Comparator.comparingDouble(i -> {
                Box box = boxes.get(i);
                return horizontal ? box.left + box.right : box.top + box.bottom;
            }));
            int middle = (from + to) / 2;
            return new Branch(bounds, build(from, middle), build(middle, to), from, to);
        }

        public void visit(Box area, IntConsumer consumer) { visit(root, area, consumer); }

        private void visit(Branch branch, Box area, IntConsumer consumer) {
            if (branch == null || !branch.bounds.intersects(area)) return;
            if (branch.left != null) {
                visit(branch.left, area, consumer);
                visit(branch.right, area, consumer);
                return;
            }
            for (int i = branch.from; i < branch.to; i++) {
                int id = order[i];
                if (boxes.get(id).intersects(area)) consumer.accept(id);
            }
        }

        public boolean any(Box area, java.util.function.IntPredicate predicate) { return any(root, area, predicate); }

        private boolean any(Branch branch, Box area, java.util.function.IntPredicate predicate) {
            if (branch == null || !branch.bounds.intersects(area)) return false;
            if (branch.left != null) return any(branch.left, area, predicate) || any(branch.right, area, predicate);
            for (int i = branch.from; i < branch.to; i++) {
                int id = order[i];
                if (boxes.get(id).intersects(area) && predicate.test(id)) return true;
            }
            return false;
        }
    }
}
