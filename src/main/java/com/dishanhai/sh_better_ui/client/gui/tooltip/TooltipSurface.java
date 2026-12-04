// Author: dishanhai
package com.dishanhai.sh_better_ui.client.gui.tooltip;

import com.dishanhai.sh_better_ui.kernel.api.tooltip.TooltipPositionResolver;
import com.dishanhai.sh_better_ui.kernel.api.tooltip.TooltipPositionResolver.Rect;
import com.dishanhai.sh_better_ui.kernel.api.tooltip.TooltipTheme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner;
import org.slf4j.LoggerFactory;

import java.util.List;

/** Draws Minecraft's native text and image components using the shared Tooltip material. */
public final class TooltipSurface {
    public static final int SAFE_MARGIN = 4;
    public static final int NEUTRAL_ACCENT = 0xff91c1e2;
    private static final org.slf4j.Logger LOGGER = LoggerFactory.getLogger(TooltipSurface.class);
    private static boolean reportedFailure;

    private TooltipSurface() {}

    public static Rect viewport(int width, int height) {
        int margin = Math.min(SAFE_MARGIN, Math.max(0, (Math.min(width, height) - 1) / 2));
        return new Rect(margin, margin, Math.max(0, width - 2 * margin), Math.max(0, height - 2 * margin));
    }

    public static boolean renderNative(GuiGraphics graphics, Font font, List<ClientTooltipComponent> components,
                                       int width, int height, int x, int y, ClientTooltipPositioner positioner,
                                       TooltipTheme theme, List<Rect> exclusions) {
        if (components.isEmpty()) return false;
        try {
            var area = viewport(width, height);
            int contentWidth = 0;
            int rowsHeight = components.size() > 1 ? 2 : 0;
            for (ClientTooltipComponent row : components) {
                contentWidth = Math.max(contentWidth, row.getWidth(font));
                rowsHeight += row.getHeight();
            }
            int inset = theme.padding();
            int w = Math.max(theme.minimumWidth(), contentWidth + 2 * inset);
            int h = rowsHeight + 2 * inset;
            // Arbitrary foreign image components keep their native behavior if they cannot fit.
            if (contentWidth + 2 * inset > area.width() || h > area.height()) return false;
            w = Math.min(w, area.width());
            Rect bounds;
            if (positioner == DefaultTooltipPositioner.INSTANCE) {
                bounds = TooltipPositionResolver.resolve(area, new Rect(x, y, 1, 1), w, h, exclusions, null).bounds();
            } else {
                var pos = positioner.positionTooltip(width, height, x, y, contentWidth, rowsHeight);
                bounds = new Rect(pos.x() - inset, pos.y() - inset, w, h);
            }
            drawNative(graphics, font, components, bounds, theme);
            return true;
        } catch (RuntimeException | LinkageError error) {
            if (!reportedFailure) {
                reportedFailure = true;
                LOGGER.warn("Tooltip adapter failed, using the platform renderer", error);
            }
            return false;
        }
    }

    private static void drawNative(GuiGraphics g, Font font, List<ClientTooltipComponent> rows,
                                   Rect bounds, TooltipTheme theme) {
        g.flush();
        g.pose().pushPose();
        try {
            g.pose().translate(0, 0, 400);
            panel(g, bounds, theme, 1);
            g.flush();
            int x = bounds.x() + theme.padding(), y = bounds.y() + theme.padding();
            int line = y;
            for (int i = 0; i < rows.size(); i++) {
                ClientTooltipComponent row = rows.get(i);
                row.renderText(font, x, line, g.pose().last().pose(), g.bufferSource());
                line += row.getHeight() + (i == 0 ? 2 : 0);
            }
            g.flush();
            line = y;
            for (int i = 0; i < rows.size(); i++) {
                ClientTooltipComponent row = rows.get(i);
                row.renderImage(font, x, line, g);
                line += row.getHeight() + (i == 0 ? 2 : 0);
            }
            g.flush();
        } finally {
            g.pose().popPose();
        }
    }

    /** Uses the same cut polygon for fill, border and shadow. */
    public static void panel(GuiGraphics g, Rect bounds, TooltipTheme theme, float opacity) {
        int x = bounds.x(), y = bounds.y(), width = bounds.width(), height = bounds.height();
        if (width < 2 || height < 2) return;
        int stroke = theme.border();
        int cut = Math.min(theme.cut(), Math.min(width, height) / 2);
        g.drawManaged(() -> {
            shape(g, x + 1, y + 2, width, height, cut, opacity(theme.shadow(), opacity));
            shape(g, x, y, width, height, cut, opacity(theme.background(), opacity));
            int ring = opacity(theme.edge(), opacity);
            int cap = Math.min(height / 2, Math.max(cut, stroke));
            g.fill(x, y + cap, x + stroke, y + height - cap, ring);
            g.fill(x + width - stroke, y + cap, x + width, y + height - cap, ring);
            for (int i = 0; i < cap; i++) {
                int inset = Math.max(0, cut - i);
                if (2 * inset >= width) continue;
                int left = x + inset, right = x + width - inset;
                if (i < stroke) {
                    g.fill(left, y + i, right, y + i + 1, ring);
                    g.fill(left, y + height - i - 1, right, y + height - i, ring);
                } else {
                    g.fill(left, y + i, left + stroke, y + i + 1, ring);
                    g.fill(right - stroke, y + i, right, y + i + 1, ring);
                    g.fill(left, y + height - i - 1, left + stroke, y + height - i, ring);
                    g.fill(right - stroke, y + height - i - 1, right, y + height - i, ring);
                }
            }
            if (cut > 1 && width > 2 * cut + 4) {
                g.fill(x + cut, y, x + width - cut, y + stroke, opacity(theme.highlight(), opacity));
                g.fill(x + cut, y, x + Math.min(width - cut, cut + 14), y + stroke, opacity(theme.accent(), opacity));
            }
        });
    }

    private static void shape(GuiGraphics g, int x, int y, int width, int height, int cut, int color) {
        if (width <= 0 || height <= 0) return;
        int middle = height - 2 * cut;
        if (middle > 0) g.fill(x, y + cut, x + width, y + cut + middle, color);
        for (int i = 0; i < cut; i++) {
            int inset = cut - i;
            if (2 * inset >= width) continue;
            g.fill(x + inset, y + i, x + width - inset, y + i + 1, color);
            g.fill(x + inset, y + height - i - 1, x + width - inset, y + height - i, color);
        }
    }

    static int opacity(int argb, float opacity) {
        return (argb & 0x00ffffff) | Math.round((argb >>> 24) * opacity) << 24;
    }
}
