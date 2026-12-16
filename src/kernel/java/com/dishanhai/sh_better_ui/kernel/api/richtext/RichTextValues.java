// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.richtext;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.Objects;

/** Bounded, locale-aware formatting that preserves the precision of integer and decimal values. */
public final class RichTextValues {
    private RichTextValues() {}

    /** Returns null for an absent value, an unknown format, or an incompatible value. */
    public static String format(Object value, String format, Locale locale) {
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(locale, "locale");
        if (value instanceof String literal && format.equals("plain")) return literal;
        var number = decimal(value);
        if (number == null || number.precision() > 4096 || Math.abs((long) number.scale()) > 4096) return null;
        return switch (format) {
            case "plain" -> number.toPlainString();
            case "integer" -> number.stripTrailingZeros().scale() > 0 ? null
                    : grouped(number, locale, 0, 0);
            case "number" -> grouped(number, locale, 0, Math.max(0, number.scale()));
            case "compact" -> {
                if (number.abs().compareTo(BigDecimal.valueOf(1000)) < 0) {
                    yield grouped(number, locale, 0, Math.max(0, number.scale()));
                }
                var normalized = number.round(new MathContext(4, RoundingMode.HALF_UP)).stripTrailingZeros();
                int exponent = normalized.precision() - normalized.scale() - 1;
                var mantissa = normalized.scaleByPowerOfTen(-exponent);
                yield grouped(mantissa, locale, 0, Math.max(0, mantissa.scale())) + "E" + exponent;
            }
            case "percent", "percent_1" -> {
                var percent = NumberFormat.getPercentInstance(locale);
                if (format.equals("percent_1")) {
                    percent.setMinimumFractionDigits(1);
                    percent.setMaximumFractionDigits(1);
                } else {
                    percent.setMaximumFractionDigits(Math.max(0, number.scale() - 2));
                }
                yield percent.format(number);
            }
            case "scientific", "engineering" -> {
                var normalized = number.stripTrailingZeros();
                if (normalized.signum() == 0) yield "0";
                int exponent = normalized.precision() - normalized.scale() - 1;
                if (format.equals("engineering")) exponent = Math.floorDiv(exponent, 3) * 3;
                var mantissa = normalized.scaleByPowerOfTen(-exponent).stripTrailingZeros();
                yield grouped(mantissa, locale, 0, Math.max(0, mantissa.scale())) + "E" + exponent;
            }
            case "duration" -> grouped(number.movePointLeft(3).setScale(1, RoundingMode.DOWN), locale, 1, 1) + " s";
            default -> null;
        };
    }

    private static BigDecimal decimal(Object value) {
        if (value instanceof BigDecimal decimal) return decimal;
        if (value instanceof BigInteger integer) return new BigDecimal(integer);
        if (value instanceof Long || value instanceof Integer || value instanceof Short || value instanceof Byte) {
            return BigDecimal.valueOf(((Number) value).longValue());
        }
        if (value instanceof Double number && Double.isFinite(number)) return BigDecimal.valueOf(number);
        if (value instanceof Float number && Float.isFinite(number)) return new BigDecimal(Float.toString(number));
        return null;
    }

    private static String grouped(BigDecimal number, Locale locale, int minimum, int maximum) {
        var formatter = NumberFormat.getNumberInstance(locale);
        if (formatter instanceof DecimalFormat decimal) decimal.setRoundingMode(RoundingMode.UNNECESSARY);
        formatter.setMinimumFractionDigits(minimum);
        formatter.setMaximumFractionDigits(maximum);
        return formatter.format(number);
    }
}
