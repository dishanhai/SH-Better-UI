// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.richtext;

import com.dishanhai.sh_better_ui.kernel.api.UiId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RichTextContextTest {
    private static final UiId DOC = UiId.parse("test:document");
    private static final UiId VALUE = UiId.parse("test:count");
    private static final UiId COLOR = UiId.parse("test:success");

    @Test
    void preservesPrecisionAndLocale() {
        assertEquals("9,223,372,036,854,775,807", RichTextValues.format(Long.MAX_VALUE, "integer", Locale.US));
        var count = new BigInteger("1234567890123456789012345678901234567890");
        assertEquals(count.toString(), RichTextValues.format(count, "plain", Locale.ROOT));
        assertEquals("1.23456789012345678901234567890123456789E39",
                RichTextValues.format(count, "scientific", Locale.US));
        assertEquals("123,456789E-9", RichTextValues.format(new BigDecimal("0.000000123456789"), "engineering", Locale.GERMANY));
        assertEquals("9.876,00000000000001", RichTextValues.format(new BigDecimal("9876.00000000000001"), "number", Locale.GERMANY));
        assertEquals("62.3%", RichTextValues.format(new BigDecimal("0.623"), "percent_1", Locale.ROOT));
        assertEquals("62.037%", RichTextValues.format(new BigDecimal("0.62037"), "percent", Locale.US));
        assertEquals("38,5 s", RichTextValues.format(38_592L, "duration", Locale.GERMANY));
        assertNull(RichTextValues.format(Double.NaN, "number", Locale.US));
        assertNull(RichTextValues.format(new BigDecimal("1E-1000000"), "plain", Locale.US));
    }

    @Test
    void resolvesNestedMarkupAndKeepsUnaffectedNodes() {
        var document = RichTextMarkup.parse(DOC, "原文 [token:test:success][b]"
                + "[value:test:count,format=integer][color:#123456][i] α[/i][/color][/b] β[/token]");
        var context = new RichTextContext(Locale.ROOT, Map.of(VALUE, Long.MAX_VALUE),
                Map.of(COLOR, new RichStyle(0xbbbb00, false, false, true, false, false, null)));
        var result = context.resolve(document);
        assertSame(document.nodes().get(0), result.nodes().get(0));
        var value = assertInstanceOf(TextRun.class, result.nodes().get(1));
        assertEquals(document.nodes().get(1).id(), value.id());
        assertEquals("9,223,372,036,854,775,807", value.text());
        assertEquals(0xbbbb00, value.style().color());
        assertTrue(value.style().bold());
        assertTrue(value.style().underlined());
        var override = assertInstanceOf(TextRun.class, result.nodes().get(2));
        assertEquals(0x123456, override.style().color());
        assertTrue(override.style().italic());
        assertEquals(0xbbbb00, assertInstanceOf(TextRun.class, result.nodes().get(3)).style().color());
    }

    @Test
    void confinesBindingsToExplicitSuppliedValuesAndBounds() {
        var binding = new BindingText(DOC, VALUE, "test:custom", "—", RichStyle.EMPTY);
        assertEquals("—", new RichTextContext(Locale.ROOT, Map.of(), Map.of()).resolve(binding).text());
        assertEquals("1 EU", new RichTextContext(Locale.ROOT, Map.of(VALUE, 1L), Map.of(),
                Map.of("test:custom", (v, l) -> v + " EU")).resolve(binding).text());
        assertEquals("—", new RichTextContext(Locale.ROOT, Map.of(VALUE, 1L), Map.of(),
                Map.of("test:custom", (v, l) -> "a".repeat(4097))).resolve(binding).text());
    }

    @Test
    void clipsAtExtendedGraphemeBoundaries() {
        var units = "中e\u0301👨‍👩‍👧‍👦Math";
        assertEquals("中e\u0301…", RichTextLayout.ellipsize(units, "…", 3,
                value -> RichTextGraphemes.ends(value).length));
        assertEquals("", RichTextLayout.ellipsize(units, "...", 2, String::length));
    }
}
