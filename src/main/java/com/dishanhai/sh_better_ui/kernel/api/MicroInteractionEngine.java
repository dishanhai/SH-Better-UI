// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api;

import com.dishanhai.sh_better_ui.client.gui.scaled.InterruptibleAnimation;
import com.dishanhai.sh_better_ui.client.gui.scaled.Spring;

import java.util.HashMap;
import java.util.Map;

/** Own one instance per view. Input, focus and operation results are supplied by that view. */
public final class MicroInteractionEngine<K> implements AutoCloseable {
    public record Style(int fill, int accent, float emphasis) {}

    private final Map<K, Control> controls = new HashMap<>();
    private long frame;
    private long now;
    private boolean reducedMotion;

    public void beginFrame(long now, boolean reducedMotion) {
        frame++;
        this.now = now;
        this.reducedMotion = reducedMotion;
    }

    /** Retargets one control from its latest sample and replaces the previous transition. */
    public Control sample(K key, Style style, boolean pressed, long durationMillis) {
        var control = controls.computeIfAbsent(key, ignored -> new Control(style));
        control.lastFrame = frame;
        control.sample(style, pressed, now, reducedMotion, durationMillis);
        return control;
    }

    /** Keep the last frame during page transitions and dispose of controls that remain absent. */
    public void endFrame() {
        controls.values().removeIf(control -> {
            if (control.lastFrame >= frame - 1) return false;
            control.transition.close();
            return true;
        });
    }

    /** Clears all control tracks. The same view may begin a new interaction session. */
    @Override public void close() {
        controls.values().forEach(control -> control.transition.close());
        controls.clear();
    }

    /** Read the sample during the current frame. A control reuses its sample on subsequent frames. */
    public static final class Control {
        private final InterruptibleAnimation transition = new InterruptibleAnimation(Spring.PANEL, 1);
        private Style target;
        private int fromFill, fromAccent, fill, accent;
        private float fromEmphasis, fromPress, targetPress, emphasis, press;
        private long lastFrame;

        private Control(Style initial) {
            target = initial;
            fromFill = fill = initial.fill();
            fromAccent = accent = initial.accent();
            fromEmphasis = emphasis = initial.emphasis();
        }

        private void sample(Style next, boolean pressed, long now, boolean reducedMotion, long duration) {
            float progress = transition.sample(now, reducedMotion);
            float nextPress = pressed ? 1 : 0;
            if (!target.equals(next) || targetPress != nextPress) {
                update(progress);
                fromFill = fill;
                fromAccent = accent;
                fromEmphasis = emphasis;
                fromPress = press;
                target = next;
                targetPress = nextPress;
                transition.snapTo(reducedMotion || duration <= 0 ? 1 : 0);
                if (!reducedMotion && duration > 0) {
                    transition.blendTo(1, now, 0, duration, InterruptibleAnimation.BlendCurve.SMOOTHSTEP);
                }
                progress = transition.value();
            }
            update(progress);
        }

        private void update(float progress) {
            fill = mixArgb(fromFill, target.fill(), progress);
            accent = mixArgb(fromAccent, target.accent(), progress);
            emphasis = fromEmphasis + (target.emphasis() - fromEmphasis) * progress;
            press = fromPress + (targetPress - fromPress) * progress;
        }

        public int fill() { return fill; }
        public int accent() { return accent; }
        public float emphasis() { return emphasis; }
        public float press() { return press; }
    }

    public static int mixArgb(int from, int to, float progress) {
        if (progress >= 1 || from == to) return to;
        if (progress <= 0) return from;
        int color = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int a = from >>> shift & 255;
            int b = to >>> shift & 255;
            color |= (a + (int) ((b - a) * progress)) << shift;
        }
        return color;
    }
}
