// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.graph;

import static com.dishanhai.sh_better_ui.kernel.api.graph.GraphGeometry.Box;

/** Retargetable viewport and visibility motion sampled by both input and paint. */
public final class GraphMotion {
    public static final class Viewport {
        private Box from;
        private Box target;
        private long started;
        private final long duration;

        public Viewport(long durationMillis) {
            if (durationMillis <= 0) throw new IllegalArgumentException("Viewport duration must be positive");
            duration = durationMillis;
        }

        public void target(Box next, long now, boolean immediate) {
            if (immediate || target == null) {
                from = target = next;
                started = now;
            } else if (!target.equals(next)) {
                from = sample(now);
                target = next;
                started = now;
            }
        }

        public Box sample(long now) {
            if (target == null) throw new IllegalStateException("Missing graph viewport");
            double t = Math.max(0, Math.min(1, (double) (now - started) / duration));
            if (from == target || t == 1) return target;
            double progress = t * t * (3 - 2 * t);
            return new Box(blend(from.left(), target.left(), progress), blend(from.top(), target.top(), progress),
                    blend(from.right(), target.right(), progress), blend(from.bottom(), target.bottom(), progress));
        }
    }

    private GraphMotion() {}

    public static float opacity(float prior, float next, float fraction, boolean immediate) {
        return immediate || Math.abs(next - prior) < .02f ? next : (float) blend(prior, next, fraction);
    }

    private static double blend(double a, double b, double fraction) {
        return a + (b - a) * fraction;
    }
}
