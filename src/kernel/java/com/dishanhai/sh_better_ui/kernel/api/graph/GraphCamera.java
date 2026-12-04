// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.graph;

import static com.dishanhai.sh_better_ui.kernel.api.graph.GraphGeometry.*;

/** Shared camera transform and interruptible fit, pan and pointer-anchored zoom. */
public final class GraphCamera {
    public record Pose(double x, double y, double scale) {}
    public enum Detail { OVERVIEW, TITLE, READING, DETAIL }
    private static final Detail[] DETAILS = Detail.values();
    private static final double[] DETAIL_SCALE = {0, .63, .93, 1.55};
    private static final double[] DETAIL_PIXELS = {0, 20, 34, 55};

    private final double minimum, maximum;
    private Pose pose = new Pose(0, 0, 1);
    private Pose target = pose;
    private Point pin;
    private Point anchor;
    private double velocityX, velocityY;

    public GraphCamera(double minimum, double maximum) {
        if (!(Double.isFinite(minimum) && Double.isFinite(maximum) && minimum > 0 && maximum >= minimum)) {
            throw new IllegalArgumentException("Invalid scale range");
        }
        this.minimum = minimum;
        this.maximum = maximum;
    }

    public Pose pose() { return pose; }
    public double requestedScale() { return target.scale; }

    public void place(double x, double y, double scale) { move(new Pose(x, y, clamp(scale)), true); }

    public void fit(Box area, Box view, double readableScale, double largestScale, boolean immediate) {
        var center = area.center();
        var scale = Math.min(Math.max(1, view.width() - 24) / Math.max(1, area.width()),
                Math.max(1, view.height() - 24) / Math.max(1, area.height()));
        move(new Pose(center.x(), center.y(), clamp(Math.max(readableScale, Math.min(largestScale, scale)))), immediate);
    }

    public void center(Point point, boolean immediate) { move(new Pose(point.x(), point.y(), pose.scale), immediate); }

    private void move(Pose next, boolean immediate) {
        pin = null;
        anchor = null;
        velocityX = velocityY = 0;
        target = next;
        if (immediate) pose = target;
    }

    public Point world(double relativeX, double relativeY) {
        return new Point(pose.x + relativeX / pose.scale, pose.y + relativeY / pose.scale);
    }

    public Box world(Box view) {
        return Box.around(new Point(pose.x, pose.y), view.width() / pose.scale, view.height() / pose.scale);
    }

    public void zoom(double relativeX, double relativeY, double scale, boolean immediate) {
        scale = clamp(scale);
        pin = new Point(relativeX, relativeY);
        anchor = world(relativeX, relativeY);
        target = new Pose(anchor.x() - relativeX / scale, anchor.y() - relativeY / scale, scale);
        velocityX = velocityY = 0;
        if (immediate) pose = target;
    }

    public void pan(double screenX, double screenY) {
        place(pose.x - screenX / pose.scale, pose.y - screenY / pose.scale, pose.scale);
    }

    public void coast(double screenXPerSecond, double screenYPerSecond) {
        velocityX = -screenXPerSecond / pose.scale;
        velocityY = -screenYPerSecond / pose.scale;
    }

    public void update(double seconds, boolean reducedMotion) {
        if (reducedMotion) {
            if (pose != target || velocityX != 0 || velocityY != 0) move(target, true);
            return;
        }
        double time = Math.min(.25, Math.max(0, seconds));
        if (Math.abs(velocityX) + Math.abs(velocityY) > .2) {
            double decay = Math.exp(-10 * time);
            double offset = (1 - decay) / 10;
            target = pose = new Pose(pose.x + velocityX * offset, pose.y + velocityY * offset, pose.scale);
            velocityX *= decay;
            velocityY *= decay;
            return;
        }
        if (pose == target) return;
        double fraction = 1 - Math.exp(-18 * time);
        double scale = pose.scale + (target.scale - pose.scale) * fraction;
        if (pin != null) pose = new Pose(anchor.x() - pin.x() / scale, anchor.y() - pin.y() / scale, scale);
        else pose = new Pose(pose.x + (target.x - pose.x) * fraction, pose.y + (target.y - pose.y) * fraction, scale);
        if (Math.abs(scale - target.scale) < .00025 && Math.hypot(pose.x - target.x, pose.y - target.y) * scale < .1) pose = target;
    }

    private double clamp(double scale) {
        if (!Double.isFinite(scale)) throw new IllegalArgumentException("Non-finite scale");
        return Math.max(minimum, Math.min(maximum, scale));
    }

    public static Detail detail(Detail previous, double scale, double smallestScreenSide) {
        int level = previous.ordinal();
        while (level < 3 && scale >= DETAIL_SCALE[level + 1] && smallestScreenSide >= DETAIL_PIXELS[level + 1]) level++;
        while (level > 0 && (scale < DETAIL_SCALE[level] * .87 || smallestScreenSide < DETAIL_PIXELS[level] * .87)) level--;
        return DETAILS[level];
    }
}
