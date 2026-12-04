// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.richtext;

import com.dishanhai.sh_better_ui.kernel.api.UiId;

import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Host-owned values and theme styles. Document data cannot register callbacks or inspect the host. */
public record RichTextContext(Locale locale, Map<UiId, ?> values, Map<UiId, RichStyle> styles,
                              Map<String, Formatter> formatters) {
    @FunctionalInterface
    public interface Formatter {
        String format(Object value, Locale locale);
    }

    public RichTextContext(Locale locale, Map<UiId, ?> values, Map<UiId, RichStyle> styles) {
        this(locale, values, styles, Map.of());
    }

    public RichTextContext {
        Objects.requireNonNull(locale, "locale");
        values = Map.copyOf(values);
        styles = Map.copyOf(styles);
        formatters = Map.copyOf(formatters);
    }

    public RichStyle resolve(RichStyle local) {
        if (local.token() == null) return local;
        var theme = styles.getOrDefault(local.token(), RichStyle.EMPTY);
        return new RichStyle(local.color() == null ? theme.color() : local.color(),
                local.bold() || theme.bold(), local.italic() || theme.italic(),
                local.underlined() || theme.underlined(), local.strikethrough() || theme.strikethrough(),
                local.obfuscated() || theme.obfuscated(), local.font() == null ? theme.font() : local.font());
    }

    public TextRun resolve(BindingText binding) {
        String text = null;
        Object value = values.get(binding.source());
        if (value != null) {
            try {
                var formatter = formatters.get(binding.format());
                text = formatter == null ? RichTextValues.format(value, binding.format(), locale)
                        : formatter.format(value, locale);
                if (text != null) RichTextInput.utf8Bytes(text, 4096);
            } catch (RuntimeException invalidValue) {
                text = null;
            }
        }
        return new TextRun(binding.id(), text == null ? binding.fallback() : text, resolve(binding.style()));
    }

    /** Resolve once per source, data or theme change. Unaffected nodes retain their identity. */
    public RichDocument resolve(RichDocument document) {
        ArrayList<InlineNode> resolved = null;
        for (int i = 0; i < document.nodes().size(); i++) {
            var node = document.nodes().get(i);
            InlineNode replacement = node;
            if (node instanceof BindingText binding) replacement = resolve(binding);
            else if (node instanceof TextRun text && text.style().token() != null) {
                replacement = new TextRun(text.id(), text.text(), resolve(text.style()));
            } else if (node instanceof LocalizedText text && text.style().token() != null) {
                replacement = new LocalizedText(text.id(), text.key(), text.fallback(), text.arguments(), resolve(text.style()));
            }
            if (replacement != node) {
                if (resolved == null) resolved = new ArrayList<>(document.nodes());
                resolved.set(i, replacement);
            }
        }
        return resolved == null ? document : new RichDocument(resolved);
    }
}
