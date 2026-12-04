// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.layout;

/** Allocates a reader and two optional sidebars within a measured viewport. */
public record WorkspaceColumns(int navigation, int content, int inspector, int gap) {
    public static WorkspaceColumns fit(int available, int navigation, int inspector,
                                       int minimumPane, int minimumContent, int gap) {
        int budget = available - minimumContent;
        int left = fitPane(navigation, budget, minimumPane, gap);
        int right = fitPane(inspector, budget - occupied(left, gap), minimumPane, gap);
        return new WorkspaceColumns(left, available - occupied(left, gap) - occupied(right, gap), right, gap);
    }

    private static int fitPane(int preferred, int budget, int minimum, int gap) {
        int width = Math.min(preferred, budget - gap);
        return width >= minimum ? width : 0;
    }

    private static int occupied(int width, int gap) {
        return width > 0 ? width + gap : 0;
    }

    public int contentLeft() {
        return occupied(navigation, gap);
    }

    public int inspectorLeft() {
        return contentLeft() + content + (inspector > 0 ? gap : 0);
    }

    /** Keeps a divider aligned to a grid and preserves the exact ends of its travel. */
    public static int resize(int origin, double delta, int minimum, int maximum, int step) {
        double requested = origin + delta;
        if (requested <= minimum) return minimum;
        if (requested >= maximum) return maximum;
        if (Math.abs(delta) < step / 2.0) return origin;
        return Math.max(minimum, Math.min(maximum, (int) (Math.round(requested / step) * step)));
    }
}
