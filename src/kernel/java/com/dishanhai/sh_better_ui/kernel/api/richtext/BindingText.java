// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.richtext;

import com.dishanhai.sh_better_ui.kernel.api.UiId;

import java.util.Objects;
import java.util.regex.Pattern;

/** A passive reference into a document-local snapshot supplied by the host. */
public record BindingText(UiId id, UiId source, String format, String fallback, RichStyle style) implements InlineNode {
    private static final Pattern FORMAT = Pattern.compile("[a-z][a-z0-9_./:-]{0,95}");

    public BindingText {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(style, "style");
        RichTextInput.utf8Bytes(fallback, 4096);
        if (format == null || !FORMAT.matcher(format).matches()) {
            throw new IllegalArgumentException("Invalid rich text value format");
        }
    }

    public TextRun fallbackRun() { return new TextRun(id, fallback, style); }
}
