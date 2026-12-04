// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.tooltip;

import com.dishanhai.sh_better_ui.kernel.api.tooltip.TooltipTypes.Density;

/** Shared material geometry and typography, in logical GUI pixels. */
public record TooltipTheme(int background, int edge, int accent, int shadow, int highlight,
                           int title, int body, int secondary, int muted, int good, int warning, int fault,
                           int border, int cut, int padding, int gap, int minimumWidth, int maximumWidth,
                           int enterMs, int exitMs) {
    public static TooltipTheme material(Density density, int accent, boolean contrast) {
        int background = contrast ? 0xff080f19 : 0xf2122030;
        int edge = contrast ? 0xff899eb1 : 0xff3c5369;
        return switch (density) {
            case MICRO -> base(background, edge, accent, 1, 1, 3, 1, 0, 184, 65);
            case LIGHT -> base(background, edge, accent, 1, 2, 5, 2, 0, 246, 85);
            case STANDARD -> base(background, edge, accent, 1, 3, 6, 3, 82, 300, 105);
            case ENGINEERING -> base(background, edge, accent, 1, 5, 8, 4, 140, 360, 145);
        };
    }

    private static TooltipTheme base(int background, int edge, int accent, int border, int cut, int padding,
                                     int gap, int min, int max, int enterMs) {
        return new TooltipTheme(background, edge, accent, 0x3a010711, 0x52668099,
                0xffedf6ff, 0xffd2e0eb, 0xffaebfd1, 0xff8296ab, 0xff94ddb7, 0xffffcf87, 0xffff9ba5,
                border, cut, padding, gap, min, max, enterMs, 90);
    }
}
