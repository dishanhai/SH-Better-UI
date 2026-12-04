// Author: dishanhai
package com.dishanhai.sh_better_ui.client.gui.tooltip;

import com.dishanhai.sh_better_ui.kernel.api.tooltip.TooltipTheme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Extension point for measurable blocks and their corresponding drawing operations. */
public final class TooltipContent {
    public interface Block {
        void layout(Font font, TooltipTheme theme, int width, List<Row> output);
    }

    @FunctionalInterface
    public interface Painter {
        void draw(GuiGraphics graphics, Font font, int x, int baseline, float opacity);
    }

    public record Row(int width, int ascent, int descent, Painter painter) {
        public int height() { return ascent + descent; }
    }

    public enum Role { LABEL, TITLE, DESCRIPTION, STATUS, LORE, ATTRIBUTION }

    /** An inline item declares both baseline extents so a mixed row never needs per-icon offsets. */
    @FunctionalInterface
    public interface Inline {
        Row measure(Font font, TooltipTheme theme);
    }

    public record InlineText(Component text, Role role) implements Inline {
        @Override
        public Row measure(Font font, TooltipTheme theme) {
            var formatted = text.getVisualOrderText();
            int ascent = font.lineHeight - 2;
            return new Row(font.width(formatted), ascent, 2,
                    (g, f, x, baseline, opacity) -> g.drawString(f, formatted, x, baseline - ascent,
                            TooltipSurface.opacity(color(role, theme), opacity), false));
        }
    }

    public record Icon(int width, int ascent, int descent, Painter painter) implements Inline {
        @Override public Row measure(Font font, TooltipTheme theme) { return new Row(width, ascent, descent, painter); }
    }

    /** Mouse icons supply their platform asset through the same measured icon contract as other input. */
    public record MouseButton(Icon icon, Component caption) implements Inline {
        @Override public Row measure(Font font, TooltipTheme theme) {
            return combined(List.of(icon.measure(font, theme), new InlineText(caption, Role.LABEL).measure(font, theme)), theme.gap());
        }
    }

    public record MouseWheel(Icon icon, Component caption) implements Inline {
        @Override public Row measure(Font font, TooltipTheme theme) {
            return new MouseButton(icon, caption).measure(font, theme);
        }
    }

    public record KeyChord(List<Inline> keys) implements Block {
        public KeyChord { keys = List.copyOf(keys); }
        @Override
        public void layout(Font font, TooltipTheme theme, int width, List<Row> output) {
            var line = new ArrayList<Row>();
            int used = 0;
            for (Inline key : keys) {
                Row part = key.measure(font, theme);
                if (!line.isEmpty() && used + theme.gap() + part.width > width) {
                    output.add(combined(List.copyOf(line), theme.gap()));
                    line.clear();
                    used = 0;
                }
                if (!line.isEmpty()) used += theme.gap();
                line.add(part);
                used += part.width;
            }
            if (!line.isEmpty()) output.add(combined(List.copyOf(line), theme.gap()));
        }
    }

    public record Text(Component text, Role role) implements Block {
        @Override
        public void layout(Font font, TooltipTheme theme, int width, List<Row> output) {
            int color = color(role, theme);
            int ascent = font.lineHeight - 2;
            for (var line : font.split(text, width)) {
                output.add(new Row(font.width(line), ascent, 2,
                        (g, f, x, baseline, opacity) -> g.drawString(f, line, x, baseline - ascent,
                                TooltipSurface.opacity(color, opacity), false)));
            }
        }
    }

    private static int color(Role role, TooltipTheme theme) {
        return switch (role) {
            case TITLE -> theme.title();
            case STATUS -> theme.accent();
            case LABEL, LORE -> theme.secondary();
            case ATTRIBUTION -> theme.muted();
            case DESCRIPTION -> theme.body();
        };
    }

    public record Divider() implements Block {
        @Override
        public void layout(Font font, TooltipTheme theme, int width, List<Row> output) {
            output.add(new Row(0, 1, 1, (g, f, x, baseline, opacity) ->
                    g.fill(x, baseline, x + Math.min(width, 28), baseline + 1,
                            TooltipSurface.opacity(theme.edge(), opacity))));
        }
    }

    public record Progress(double fraction) implements Block {
        @Override
        public void layout(Font font, TooltipTheme theme, int width, List<Row> output) {
            int bar = Math.min(width, 100);
            int completed = (int) Math.round(Math.max(0, Math.min(1, fraction)) * bar);
            output.add(new Row(bar, 2, 2, (g, f, x, baseline, opacity) -> {
                g.fill(x, baseline - 1, x + bar, baseline + 1, TooltipSurface.opacity(theme.edge(), opacity));
                g.fill(x, baseline - 1, x + completed, baseline + 1, TooltipSurface.opacity(theme.accent(), opacity));
            }));
        }
    }

    public record Keycap(Component caption) implements Block, Inline {
        @Override
        public Row measure(Font font, TooltipTheme theme) {
            return shape(font, theme, caption.getVisualOrderText());
        }

        @Override
        public void layout(Font font, TooltipTheme theme, int width, List<Row> output) {
            for (var line : font.split(caption, Math.max(1, width - 6))) {
                output.add(shape(font, theme, line));
            }
        }

        private static Row shape(Font font, TooltipTheme theme, net.minecraft.util.FormattedCharSequence line) {
            int ascent = font.lineHeight - 2;
            int w = font.width(line) + 6;
            return new Row(w, ascent + 2, 4, (g, f, x, baseline, opacity) -> {
                g.renderOutline(x, baseline - ascent - 2, w, ascent + 6,
                        TooltipSurface.opacity(theme.edge(), opacity));
                g.drawString(f, line, x + 3, baseline - ascent, TooltipSurface.opacity(theme.title(), opacity), false);
            });
        }
    }

    public record MetricRow(Component label, Component value) implements Block {
        @Override
        public void layout(Font font, TooltipTheme theme, int width, List<Row> output) {
            Row left = new InlineText(label, Role.LABEL).measure(font, theme);
            Row right = new InlineText(value, Role.DESCRIPTION).measure(font, theme);
            if (left.width + right.width + theme.gap() <= width) {
                output.add(combined(List.of(left, right), theme.gap()));
            } else {
                new Text(label, Role.LABEL).layout(font, theme, width, output);
                new Text(value, Role.DESCRIPTION).layout(font, theme, width, output);
            }
        }
    }

    public record MetricGrid(List<MetricRow> metrics) implements Block {
        public MetricGrid { metrics = List.copyOf(metrics); }
        @Override
        public void layout(Font font, TooltipTheme theme, int width, List<Row> output) {
            int column = 0;
            for (MetricRow metric : metrics) column = Math.max(column, font.width(metric.label));
            for (MetricRow metric : metrics) {
                Row left = new InlineText(metric.label, Role.LABEL).measure(font, theme);
                Row right = new InlineText(metric.value, Role.DESCRIPTION).measure(font, theme);
                if (column + right.width + theme.gap() <= width) {
                    output.add(combined(List.of(new Row(column, left.ascent, left.descent, left.painter), right), theme.gap()));
                } else metric.layout(font, theme, width, output);
            }
        }
    }

    public record Archive(Component title, List<Block> fields) implements Block {
        public Archive { fields = List.copyOf(fields); }
        @Override
        public void layout(Font font, TooltipTheme theme, int width, List<Row> output) {
            new Text(title, Role.TITLE).layout(font, theme, width, output);
            for (Block field : fields) field.layout(font, theme, width, output);
        }
    }

    public record Pagination(Component position, List<Inline> controls) implements Block {
        public Pagination { controls = List.copyOf(controls); }
        @Override
        public void layout(Font font, TooltipTheme theme, int width, List<Row> output) {
            new Text(position, Role.LABEL).layout(font, theme, width, output);
            new KeyChord(controls).layout(font, theme, width, output);
        }
    }

    @FunctionalInterface
    public interface PreviewPainter {
        void draw(GuiGraphics graphics, int x, int y, int width, int height, float opacity);
    }

    public record Preview(int intrinsicWidth, int intrinsicHeight, PreviewPainter preview) implements Block {
        @Override
        public void layout(Font font, TooltipTheme theme, int width, List<Row> output) {
            int w = Math.min(width, intrinsicWidth);
            int h = Math.max(1, Math.round(intrinsicHeight * w / (float) intrinsicWidth));
            output.add(new Row(w, h, 0, (g, f, x, baseline, alpha) -> preview.draw(g, x, baseline - h, w, h, alpha)));
        }
    }

    private static Row combined(List<Row> parts, int gap) {
        int width = 0, ascent = 0, descent = 0;
        for (Row part : parts) {
            width += part.width;
            ascent = Math.max(ascent, part.ascent);
            descent = Math.max(descent, part.descent);
        }
        return new Row(width + Math.max(0, parts.size() - 1) * gap, ascent, descent, (g, f, x, baseline, opacity) -> {
            int cursor = x;
            for (Row part : parts) {
                part.painter.draw(g, f, cursor, baseline, opacity);
                cursor += part.width + gap;
            }
        });
    }

    public record Layout(List<Row> rows, int width, int height) {}

    private TooltipContent() {}

    public static Layout layout(Font font, TooltipTheme theme, int maximumWidth, List<? extends Block> blocks) {
        var rows = new ArrayList<Row>();
        for (Block block : blocks) block.layout(font, theme, maximumWidth, rows);
        int width = 0, height = 0;
        for (Row row : rows) {
            width = Math.max(width, row.width);
            height += row.height();
        }
        return new Layout(List.copyOf(rows), width, height + Math.max(0, rows.size() - 1) * theme.gap());
    }
}
