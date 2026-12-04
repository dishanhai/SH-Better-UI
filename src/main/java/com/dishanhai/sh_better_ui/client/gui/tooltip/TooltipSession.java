// Author: dishanhai
package com.dishanhai.sh_better_ui.client.gui.tooltip;

import com.dishanhai.sh_better_ui.kernel.api.tooltip.TooltipLifecycle;
import com.dishanhai.sh_better_ui.kernel.api.tooltip.TooltipPositionResolver;
import com.dishanhai.sh_better_ui.kernel.api.tooltip.TooltipPositionResolver.Rect;
import com.dishanhai.sh_better_ui.kernel.api.tooltip.TooltipTheme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.locale.Language;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/** Screen-owned hover session. Structured rows are laid out again only when their inputs change. */
public final class TooltipSession {
    private final TooltipLifecycle lifecycle = new TooltipLifecycle();
    private TooltipPositionResolver.Placement placement;
    private TooltipContent.Layout layout;
    private Font font;
    private Language language;
    private TooltipTheme theme;
    private int width;
    private Object revision;
    private int fromWidth, fromHeight, targetWidth, targetHeight;
    private long resizedAt;

    public boolean show(GuiGraphics g, Font drawFont, Object target, Object contentRevision,
                        Supplier<List<? extends TooltipContent.Block>> content, Rect anchor, List<Rect> exclusions,
                        TooltipTheme material, long now, int delay, boolean reducedMotion) {
        var view = TooltipSurface.viewport(g.guiWidth(), g.guiHeight());
        int padding = material.padding();
        int available = Math.max(1, Math.min(view.width(), material.maximumWidth()) - 2 * padding);
        var lang = Language.getInstance();
        if (layout == null || font != drawFont || language != lang || width != available
                || !material.equals(theme) || !Objects.equals(revision, contentRevision)) {
            layout = TooltipContent.layout(drawFont, material, available, content.get());
            font = drawFont;
            width = available;
            language = lang;
            theme = material;
            revision = contentRevision;
        }
        if (layout.width() + 2 * padding > view.width() || layout.height() + 2 * padding > view.height()) {
            lifecycle.clear();
            placement = null;
            return false;
        }
        int w = Math.min(view.width(), Math.max(material.minimumWidth(), layout.width() + 2 * padding));
        int h = layout.height() + 2 * padding;
        if (placement == null || reducedMotion) {
            fromWidth = targetWidth = w;
            fromHeight = targetHeight = h;
        } else if (w != targetWidth || h != targetHeight) {
            fromWidth = placement.bounds().width();
            fromHeight = placement.bounds().height();
            targetWidth = w;
            targetHeight = h;
            resizedAt = now;
        }
        float t = Math.max(0, Math.min(1, (now - resizedAt) / (float) material.enterMs()));
        float eased = t * t * (3 - 2 * t);
        placement = TooltipPositionResolver.resolve(view, anchor,
                Math.round(fromWidth + (targetWidth - fromWidth) * eased),
                Math.round(fromHeight + (targetHeight - fromHeight) * eased),
                exclusions, placement == null ? null : placement.side());
        var frame = lifecycle.show(target, contentRevision, now, delay, reducedMotion ? 0 : material.enterMs());
        draw(g, frame.opacity());
        return true;
    }

    public void hide(GuiGraphics g, long now, boolean reducedMotion) {
        if (placement == null) return;
        var frame = lifecycle.hide(now, reducedMotion ? 0 : theme.exitMs());
        if (frame.phase() == TooltipLifecycle.Phase.HIDDEN) clear();
        else draw(g, frame.opacity());
    }

    public void clear() {
        lifecycle.clear();
        placement = null;
        layout = null;
        revision = null;
        language = null;
    }

    private void draw(GuiGraphics g, float opacity) {
        if (opacity < .035f) return;
        Rect bounds = placement.bounds();
        g.pose().pushPose();
        try {
            g.pose().translate(0, 0, 400);
            TooltipSurface.panel(g, bounds, theme, opacity);
            int padding = theme.padding();
            if (bounds.width() <= 2 * padding || bounds.height() <= 2 * padding) return;
            int x = bounds.x() + padding;
            int y = bounds.y() + padding;
            g.enableScissor(x, y, bounds.right() - padding, bounds.bottom() - padding);
            try {
                g.drawManaged(() -> {
                    int top = y;
                    for (var row : layout.rows()) {
                        row.painter().draw(g, font, x, top + row.ascent(), opacity);
                        top += row.height() + theme.gap();
                    }
                });
            } finally {
                g.disableScissor();
            }
        } finally {
            g.pose().popPose();
        }
    }
}
