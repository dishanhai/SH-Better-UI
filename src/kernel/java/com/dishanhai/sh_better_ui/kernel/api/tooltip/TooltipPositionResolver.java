// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.tooltip;

import java.util.List;

/** Resolves anchors and exclusions in logical GUI pixels. */
public final class TooltipPositionResolver {
    public enum Side { RIGHT, LEFT, BELOW, ABOVE }

    public record Rect(int x, int y, int width, int height) {
        public int right() { return x + width; }
        public int bottom() { return y + height; }

        public long intersection(Rect other) {
            return (long) Math.max(0, Math.min(right(), other.right()) - Math.max(x, other.x))
                    * Math.max(0, Math.min(bottom(), other.bottom()) - Math.max(y, other.y));
        }
    }

    public record Placement(Rect bounds, Side side) {}

    private static final Side[] SIDES = Side.values();

    private TooltipPositionResolver() {}

    public static Placement resolve(Rect viewport, Rect anchor, int width, int height, List<Rect> exclusions, Side previous) {
        int w = Math.min(width, viewport.width);
        int h = Math.min(height, viewport.height);
        Placement best = null;
        long bestPenalty = Long.MAX_VALUE;
        for (Side side : SIDES) {
            int x = switch (side) {
                case RIGHT -> anchor.right() + 10;
                case LEFT -> anchor.x - 10 - w;
                default -> anchor.x + (anchor.width - w) / 2;
            };
            int y = switch (side) {
                case BELOW -> anchor.bottom() + 8;
                case ABOVE -> anchor.y - 8 - h;
                default -> anchor.y - 9;
            };
            int cx = Math.max(viewport.x, Math.min(x, viewport.right() - w));
            int cy = Math.max(viewport.y, Math.min(y, viewport.bottom() - h));
            Rect bounds = new Rect(cx, cy, w, h);
            long penalty = 100 * bounds.intersection(anchor)
                    + 8L * (Math.abs(cx - x) + Math.abs(cy - y));
            for (Rect exclusion : exclusions) penalty += 4 * bounds.intersection(exclusion);
            if (side == previous) penalty -= 48;
            if (penalty < bestPenalty) {
                best = new Placement(bounds, side);
                bestPenalty = penalty;
            }
        }
        return best;
    }
}
