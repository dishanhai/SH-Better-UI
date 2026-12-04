// Author: dishanhai
package com.dishanhai.sh_better_ui.client.visual;

import com.dishanhai.sh_better_ui.kernel.api.UiId;
import com.dishanhai.sh_better_ui.kernel.api.richtext.BindingText;
import com.dishanhai.sh_better_ui.kernel.api.richtext.ImageNode;
import com.dishanhai.sh_better_ui.kernel.api.richtext.LocalizedText;
import com.dishanhai.sh_better_ui.kernel.api.richtext.ParagraphBreak;
import com.dishanhai.sh_better_ui.kernel.api.richtext.RichDocument;
import com.dishanhai.sh_better_ui.kernel.api.richtext.RichExtensionNode;
import com.dishanhai.sh_better_ui.kernel.api.richtext.RichObjectNode;
import com.dishanhai.sh_better_ui.kernel.api.richtext.RichStyle;
import com.dishanhai.sh_better_ui.kernel.api.richtext.RichText;
import com.dishanhai.sh_better_ui.kernel.api.richtext.TextRun;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.locale.Language;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.FormattedCharSink;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.FontDescription;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Client-owned adapter between Minecraft component runs and the passive rich document model. */
public final class RichTextComponents {
    private RichTextComponents() {}

    /**
     * A resolved document and its composed native styles. The immutable map includes native hover, click and insertion
     * metadata for a trusted host to interpret on the client thread. The adapter never dispatches actions.
     */
    public record Snapshot(RichDocument document, Map<UiId, Style> nativeStyles, boolean visualOrder) {
        public Snapshot(RichDocument document, Map<UiId, Style> nativeStyles) {
            this(document, nativeStyles, false);
        }

        public Snapshot {
            Objects.requireNonNull(document, "document");
            nativeStyles = Map.copyOf(nativeStyles);
        }
    }

    /**
     * Visit Minecraft's logical styled runs in the current language. Keep the original Component in the host and
     * resolve again on language or source changes. IDs are stable for an unchanged run sequence.
     */
    public static Snapshot resolve(UiId prefix, Component source) {
        Objects.requireNonNull(prefix, "prefix");
        Objects.requireNonNull(source, "source");
        var document = RichText.document(prefix);
        var styles = new LinkedHashMap<UiId, Style>();
        source.visit((nativeStyle, text) -> {
            if (!text.isEmpty()) {
                appendRun(prefix, document, styles, nativeStyle, text);
            }
            return Optional.empty();
        }, Style.EMPTY);
        return new Snapshot(document.build(), styles);
    }

    /**
     * Capture an already ordered glyph sequence. Equal adjacent native styles share one run.
     * Forward traversal order is authoritative, including when the original sink indices run backwards.
     */
    public static Snapshot resolve(UiId prefix, FormattedCharSequence source) {
        Objects.requireNonNull(prefix, "prefix");
        Objects.requireNonNull(source, "source");
        var document = RichText.document(prefix);
        var styles = new LinkedHashMap<UiId, Style>();
        class Runs implements FormattedCharSink {
            private final StringBuilder text = new StringBuilder();
            private Style current;

            @Override
            public boolean accept(int index, Style style, int codePoint) {
                if (!style.equals(current)) {
                    flush();
                    current = style;
                }
                text.appendCodePoint(codePoint);
                return true;
            }

            private void flush() {
                if (text.length() == 0) return;
                appendRun(prefix, document, styles, current, text.toString());
                text.setLength(0);
            }
        }
        var runs = new Runs();
        source.accept(runs);
        runs.flush();
        return new Snapshot(document.build(), styles, true);
    }

    private static void appendRun(UiId prefix, RichText.Builder document, Map<UiId, Style> styles,
                                  Style nativeStyle, String text) {
        var id = new UiId(prefix.namespace(), prefix.path() + "/node_" + styles.size());
        document.text(id, text, style(nativeStyle));
        styles.put(id, nativeStyle);
    }

    /** Project a logical rich document to Minecraft's current-language visual order. */
    public static FormattedCharSequence toFormattedCharSequence(RichDocument document) {
        return Language.getInstance().getVisualOrder(toComponent(document));
    }

    /** Emit a captured visual sequence directly, with UTF-16 indices in visual order. */
    public static FormattedCharSequence toFormattedCharSequence(Snapshot snapshot) {
        if (!snapshot.visualOrder()) return Language.getInstance().getVisualOrder(toComponent(snapshot));
        var runs = new ArrayList<FormattedCharSequence>();
        int[] offset = {0};
        toComponent(snapshot).visit((nativeStyle, text) -> {
            int base = offset[0];
            var sequence = FormattedCharSequence.forward(text, nativeStyle);
            runs.add(sink -> sequence.accept((index, style, point) -> sink.accept(base + index, style, point)));
            offset[0] += text.length();
            return Optional.empty();
        }, Style.EMPTY);
        return FormattedCharSequence.composite(runs);
    }

    /** Construct a native component so current-language translation and its fallback use Minecraft formatting. */
    public static MutableComponent localized(LocalizedText text) {
        Objects.requireNonNull(text, "text");
        return Component.translatableWithFallback(text.key(), text.fallback(), text.arguments().toArray())
                .setStyle(nativeStyle(text.style()));
    }

    /**
     * Export a fresh native text projection. Paragraph spacing becomes a newline and non-text nodes use their alt text.
     * Native interaction metadata is kept in Snapshot, outside this passive document projection.
     */
    public static MutableComponent toComponent(RichDocument document) {
        return toComponent(document, Map.of());
    }

    /** Restore native styles from a trusted snapshot. The receiving Screen controls any resulting actions. */
    public static MutableComponent toComponent(Snapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        return toComponent(snapshot.document(), snapshot.nativeStyles());
    }

    private static MutableComponent toComponent(RichDocument document, Map<UiId, Style> nativeStyles) {
        Objects.requireNonNull(document, "document");
        var result = Component.empty();
        for (var node : document.nodes()) {
            if (node instanceof TextRun run) {
                var style = nativeStyles.get(run.id());
                result.append(Component.literal(run.text()).setStyle(style != null ? style : nativeStyle(run.style())));
            } else if (node instanceof BindingText binding) {
                result.append(Component.literal(binding.fallback()).setStyle(nativeStyle(binding.style())));
            } else if (node instanceof LocalizedText text) {
                result.append(localized(text));
            } else if (node instanceof ParagraphBreak) {
                result.append("\n");
            } else if (node instanceof ImageNode image) {
                result.append(image.altText());
            } else if (node instanceof RichObjectNode object) {
                result.append(object.altText());
            } else if (node instanceof RichExtensionNode extension) {
                result.append(extension.altText());
            } else {
                throw new IllegalArgumentException("Node kind has no native Component projection");
            }
        }
        return result;
    }

    /** Extract only the visual fields of a composed native style. */
    public static RichStyle style(Style style) {
        Objects.requireNonNull(style, "style");
        var color = style.getColor();
        var font = style.getFont();
        return new RichStyle(color == null ? null : color.getValue(), style.isBold(), style.isItalic(),
                style.isUnderlined(), style.isStrikethrough(), style.isObfuscated(),
                font instanceof FontDescription.Resource resource && !font.equals(Style.EMPTY.getFont())
                        ? UiId.parse(resource.id().toString()) : null);
    }

    /** A null font uses Minecraft's default font and its resource-pack glyph providers. */
    public static Style nativeStyle(RichStyle style) {
        Objects.requireNonNull(style, "style");
        if (style.equals(RichStyle.EMPTY)) return Style.EMPTY;
        var result = Style.EMPTY.withBold(style.bold()).withItalic(style.italic()).withUnderlined(style.underlined())
                .withStrikethrough(style.strikethrough()).withObfuscated(style.obfuscated());
        if (style.color() != null) result = result.withColor(style.color());
        if (style.font() != null) result = result.withFont(new FontDescription.Resource(Identifier.parse(style.font().toString())));
        return result;
    }
}
