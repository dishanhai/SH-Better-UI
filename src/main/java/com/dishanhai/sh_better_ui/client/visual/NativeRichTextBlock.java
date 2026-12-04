// Author: dishanhai
package com.dishanhai.sh_better_ui.client.visual;

import com.dishanhai.sh_better_ui.kernel.api.UiId;
import com.dishanhai.sh_better_ui.kernel.api.richtext.BindingText;
import com.dishanhai.sh_better_ui.kernel.api.richtext.ImageNode;
import com.dishanhai.sh_better_ui.kernel.api.richtext.RichDocument;
import com.dishanhai.sh_better_ui.kernel.api.richtext.RichLayoutSnapshot;
import com.dishanhai.sh_better_ui.kernel.api.richtext.RichLayoutSnapshot.Fragment;
import com.dishanhai.sh_better_ui.kernel.api.richtext.RichLayoutSnapshot.LineBox;
import com.dishanhai.sh_better_ui.kernel.api.richtext.RichLayoutSnapshot.Rect;
import com.dishanhai.sh_better_ui.kernel.api.richtext.RichObjectNode;
import com.dishanhai.sh_better_ui.kernel.api.richtext.RichTextContext;
import com.dishanhai.sh_better_ui.kernel.api.richtext.RichTextLayout;
import com.dishanhai.sh_better_ui.kernel.api.richtext.RichTextSelection;
import com.dishanhai.sh_better_ui.kernel.api.richtext.RichTextSelection.Position;
import com.dishanhai.sh_better_ui.kernel.api.richtext.RichTextSelection.Span;
import com.dishanhai.sh_better_ui.kernel.api.richtext.RichTextValues;
import com.dishanhai.sh_better_ui.kernel.api.richtext.TextRun;
import com.dishanhai.sh_better_ui.client.gui.scaled.UiPreferences;
import com.dishanhai.sh_better_ui.client.gui.text.UiHudRichText;
import com.dishanhai.sh_better_ui.kernel.api.text.TextReadabilityPalette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** A measured UUK text block for native widgets that already own scrolling, clipping and input. */
public final class NativeRichTextBlock {
    public enum Align { LEFT, CENTER, RIGHT }

    private final RichDocument source;
    private final RichDocument resolved;
    private final RichTextContext context;
    private final RichTextView.VanillaFont metrics;
    private final RichLayoutSnapshot layout;
    private final Map<Fragment, FormattedCharSequence> sequences = new HashMap<>();
    private final Map<UiId, RichTextImages.Image> textures = new HashMap<>();
    private final RichInlineObjects objects;
    private final Map<UiId, Style> styles;
    private final String text;

    private NativeRichTextBlock(RichDocument source, RichTextContext context, Font font,
                                Map<UiId, Style> styles, int width, Align align, int leading, boolean visualOrder) {
        this.source = source;
        this.context = context;
        this.styles = styles;
        resolved = RichTextView.resolve(context == null ? source : context.resolve(source));
        text = RichTextComponents.toComponent(resolved).getString();
        metrics = new RichTextView.VanillaFont(font, styles, new HashMap<>(), leading, visualOrder);
        var measured = RichTextLayout.layout(resolved, width, metrics);
        layout = align == Align.LEFT ? measured : align(measured, align);
        boolean hasObjects = false;
        for (var line : layout.lines()) for (var fragment : line.fragments()) {
            if (fragment.node() instanceof TextRun run) {
                sequences.put(fragment, metrics.sequence(run, fragment.text()));
            } else if (fragment.node() instanceof RichObjectNode) hasObjects = true;
            else if (fragment.node() instanceof ImageNode image && image.texture().path().startsWith("textures/")
                    && image.texture().path().endsWith(".png")) {
                var texture = ResourceLocation.tryParse(image.texture().toString());
                if (texture != null && Minecraft.getInstance().getResourceManager().getResource(texture).isPresent()) {
                    textures.put(image.texture(), new RichTextImages.Image(texture, image.intrinsicWidth(),
                            image.intrinsicHeight(), 0, 0, image.intrinsicWidth(), image.intrinsicHeight()));
                }
            }
        }
        objects = hasObjects ? new RichInlineObjects() : null;
    }

    public static NativeRichTextBlock prepare(RichDocument source, RichTextContext context, Font font,
                                             int width, Align align) {
        return prepare(source, context, font, width, align, 0);
    }

    /** Extra leading is measured with the same layout used for drawing and caret hit testing. */
    public static NativeRichTextBlock prepare(RichDocument source, RichTextContext context, Font font,
                                              int width, Align align, int leading) {
        if (leading < 0) throw new IllegalArgumentException("Negative rich text leading");
        return new NativeRichTextBlock(source, context, font, Map.of(), width, align, leading, false);
    }

    public static NativeRichTextBlock prepare(RichTextComponents.Snapshot source, Font font, int width) {
        return prepare(source, font, width, 0);
    }

    /** Extra vertical space between native text lines, in logical GUI pixels. */
    public static NativeRichTextBlock prepare(RichTextComponents.Snapshot source, Font font, int width, int leading) {
        if (leading < 0) throw new IllegalArgumentException("Negative rich text leading");
        return new NativeRichTextBlock(source.document(), null, font, source.nativeStyles(), width, Align.LEFT, leading,
                source.visualOrder());
    }

    public RichLayoutSnapshot layout() { return layout; }

    public Position caret(double x, double y) {
        var rows = layout.visibleLines(y, Math.nextUp(y));
        if (rows.isEmpty()) return null;
        Fragment closest = null;
        double distance = Double.POSITIVE_INFINITY;
        for (var fragment : rows.get(0).fragments()) {
            if (!(fragment.node() instanceof TextRun)) continue;
            var bounds = fragment.bounds();
            double next = Math.max(0, Math.max(bounds.x() - x, x - bounds.x() - bounds.width()));
            if (next < distance) {
                closest = fragment;
                distance = next;
            }
        }
        return closest == null || !metrics.supportsCaret(closest.text()) ? null
                : RichTextSelection.caret(closest, x, metrics);
    }

    public Position firstCaret() {
        for (var node : resolved.nodes()) if (node instanceof TextRun run) return new Position(run.id(), 0);
        return null;
    }

    public Position lastCaret() {
        for (int i = resolved.nodes().size() - 1; i >= 0; i--) {
            if (resolved.nodes().get(i) instanceof TextRun run) return new Position(run.id(), run.text().length());
        }
        return null;
    }

    public String copy(RichTextSelection selection) { return selection.copy(resolved); }

    public String text() { return text; }

    public int offsetOf(Position position) { return RichTextSelection.offsetOf(resolved, position); }

    public Position positionAt(int offset) { return RichTextSelection.positionAt(resolved, offset); }

    public Component copyFormatted(RichTextSelection selection) {
        return RichTextComponents.toComponent(selection.slice(resolved), styles);
    }

    public List<Rect> selectionBounds(RichTextSelection selection) {
        var spans = selection.spans(resolved);
        var result = new ArrayList<Rect>();
        for (var row : layout.lines()) for (var fragment : row.fragments()) {
            var rect = selectionBounds(fragment, spans.get(fragment.node().id()));
            if (rect != null) result.add(rect);
        }
        return List.copyOf(result);
    }

    private Rect selectionBounds(Fragment fragment, Span span) {
        if (span == null) return null;
        var box = fragment.bounds();
        if (box.x() >= layout.width() || box.width() <= 0 || box.height() <= 0) return null;
        if (!(fragment.node() instanceof TextRun run)) return box;
        if (!metrics.supportsCaret(fragment.text())) return null;
        int start = Math.max(0, span.start() - fragment.textOffset());
        int end = Math.min(fragment.text().length(), span.end() - fragment.textOffset());
        if (end <= start) return null;
        int left = box.x() + metrics.width(run, fragment.text().substring(0, start));
        int right = Math.min(layout.width(), box.x() + metrics.width(run, fragment.text().substring(0, end)));
        return right > left ? new Rect(left, box.y(), right - left, box.height()) : null;
    }

    /** An authored formatter may shorten the label. Keep the original value available for copying. */
    public String exactValue(UiId id) {
        if (context != null) for (var node : source.nodes()) {
            if (node instanceof BindingText binding && binding.id().equals(id)) {
                return RichTextValues.format(context.values().get(binding.source()), "plain", context.locale());
            }
        }
        return null;
    }

    public void draw(GuiGraphics graphics, int x, int y, int color) {
        draw(graphics, x, y, color, null, 0);
    }

    /** The caller supplies the widget's clip and owns the selection state. */
    public void draw(GuiGraphics graphics, int x, int y, int color, RichTextSelection selection, int selectionColor) {
        Map<UiId, Span> spans = selection == null ? Map.of() : selection.spans(resolved);
        for (var line : layout.lines()) paintLine(graphics, line, x, y, color, spans, selectionColor, null, null);
    }

    /** Paint native glyphs against a known host surface after measuring and wrapping the block. */
    public void drawReadable(GuiGraphics graphics, int x, int y, int color, UiPreferences preferences,
                             TextReadabilityPalette palette) {
        for (var line : layout.lines()) paintLine(graphics, line, x, y, color, Map.of(), 0, preferences, palette);
    }

    /** Paint an already measured row at its host's line origin, for virtualized native lists. */
    public void drawLine(GuiGraphics graphics, int index, int x, int y, int color) {
        var line = layout.lines().get(index);
        paintLine(graphics, line, x, y - line.y(), color, Map.of(), 0, null, null);
    }

    private void paintLine(GuiGraphics graphics, LineBox line, int x, int y, int color,
                           Map<UiId, Span> spans, int selectionColor, UiPreferences preferences,
                           TextReadabilityPalette palette) {
        for (var fragment : line.fragments()) {
            var box = fragment.bounds();
            if (box.x() >= layout.width() || box.width() == 0 || box.height() == 0) continue;
            var mark = selectionBounds(fragment, spans.get(fragment.node().id()));
            if (mark != null) graphics.fill(x + mark.x(), y + mark.y(), x + mark.x() + mark.width(),
                    y + mark.y() + mark.height(), selectionColor);
            if (fragment.node() instanceof TextRun run) {
                var sequence = sequences.get(fragment);
                if (palette == null) graphics.drawString(metrics.font(), sequence, x + box.x(), y + box.y(), color, false);
                else UiHudRichText.draw(graphics, metrics.font(), sequence, x + box.x(), y + box.y(), color, preferences, palette);
            } else if (fragment.node() instanceof RichObjectNode node) {
                graphics.pose().pushPose();
                try {
                    graphics.pose().translate(x, y, 0);
                    if (!RichInlinePainter.paintPassive(graphics, box, node, objects, objects.ingredient(node.content()))) {
                        RichTextView.paintPlaceholder(graphics, metrics.font(), box, node.altText());
                    }
                } finally {
                    graphics.pose().popPose();
                }
            } else if (fragment.node() instanceof ImageNode image) {
                var texture = textures.get(image.texture());
                graphics.pose().pushPose();
                try {
                    graphics.pose().translate(x, y, 0);
                    if (texture == null) RichTextView.paintPlaceholder(graphics, metrics.font(), box, image.altText());
                    else RichTextView.paintImage(graphics, box, texture);
                } finally {
                    graphics.pose().popPose();
                }
            }
        }
    }

    private static RichLayoutSnapshot align(RichLayoutSnapshot layout, Align align) {
        List<LineBox> rows = layout.lines().stream().map(line -> {
            int contentWidth = line.fragments().stream().mapToInt(fragment ->
                    fragment.bounds().x() + fragment.bounds().width()).max().orElse(0);
            int offset = Math.max(0, layout.width() - contentWidth) / (align == Align.CENTER ? 2 : 1);
            var fragments = line.fragments().stream().map(fragment -> {
                var box = fragment.bounds();
                return new Fragment(fragment.node(), fragment.text(),
                        new Rect(box.x() + offset, box.y(), box.width(), box.height()), fragment.textOffset());
            }).toList();
            return new LineBox(line.y(), line.baseline(), line.height(), fragments);
        }).toList();
        return new RichLayoutSnapshot(layout.width(), layout.height(), rows);
    }
}
