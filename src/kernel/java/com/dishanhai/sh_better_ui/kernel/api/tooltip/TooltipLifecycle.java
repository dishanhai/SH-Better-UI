// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.tooltip;

import java.util.Objects;

/** A hover session can reverse in place; a content revision never resets its clock. */
public final class TooltipLifecycle {
    public enum Phase { HIDDEN, PENDING, ENTERING, VISIBLE, UPDATING, EXITING }
    public record Frame(Phase phase, float opacity) {}

    private Object target;
    private Object revision;
    private long readyAt;
    private long began;
    private float from;
    private boolean leaving;
    private int duration;

    public Frame show(Object key, Object contentRevision, long now, int delayMs, int durationMs) {
        float opacity = sample(now);
        boolean changed = !Objects.equals(target, key);
        boolean updating = !changed && !Objects.equals(revision, contentRevision);
        if (changed || leaving) {
            from = opacity;
            readyAt = opacity == 0 ? now + delayMs : now;
            began = readyAt;
            duration = durationMs;
        }
        target = key;
        revision = contentRevision;
        leaving = false;
        opacity = sample(now);
        if (now < readyAt) return new Frame(Phase.PENDING, 0);
        return new Frame(updating ? Phase.UPDATING : opacity == 1 ? Phase.VISIBLE : Phase.ENTERING, opacity);
    }

    public Frame hide(long now, int durationMs) {
        if (!leaving) {
            from = sample(now);
            began = now;
            duration = durationMs;
            leaving = true;
        }
        float opacity = sample(now);
        if (opacity == 0) clear();
        return new Frame(opacity == 0 ? Phase.HIDDEN : Phase.EXITING, opacity);
    }

    public void clear() {
        target = revision = null;
        leaving = false;
    }

    private float sample(long now) {
        if (target == null || !leaving && now < readyAt) return 0;
        float t = duration == 0 ? 1 : Math.max(0, Math.min(1, (now - began) / (float) duration));
        return from + ((leaving ? 0 : 1) - from) * t;
    }
}
