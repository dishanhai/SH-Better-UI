// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.tooltip;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;

/** Keeps the source precision and separates the mantissa, exponent and scale unit. */
public final class TooltipNumberFormatter {
    public enum Notation { FULL, GROUPED, SCIENTIFIC, ENGINEERING, CHINESE }

    public record Formatted(String mantissa, Long exponent, String scaleUnit, String exact) {}

    private static final String[] CHINESE_UNITS = {"", "万", "亿", "兆"};

    private TooltipNumberFormatter() {}

    public static Formatted format(BigInteger value, Notation notation, int significantDigits) {
        return format(new BigDecimal(value), notation, significantDigits);
    }

    public static Formatted format(BigDecimal value, Notation notation, int significantDigits) {
        // BigDecimal.toString may use an exponent for extreme scales and is still round-trip exact.
        String exact = value.toString();
        if (notation == Notation.FULL || notation == Notation.GROUPED) {
            String plain = value.toPlainString();
            return new Formatted(notation == Notation.GROUPED ? group(plain) : plain, null, "", exact);
        }
        if (value.signum() == 0) return new Formatted("0", null, "", exact);
        BigDecimal rounded = value.round(new MathContext(Math.max(1, significantDigits), RoundingMode.HALF_UP));
        long magnitude = (long) rounded.precision() - rounded.scale() - 1;
        long exponent = switch (notation) {
            case CHINESE -> Math.floorDiv(magnitude, 4) * 4;
            case ENGINEERING -> Math.floorDiv(magnitude, 3) * 3;
            default -> magnitude;
        };
        if (notation == Notation.CHINESE && (exponent < 0 || exponent / 4 >= CHINESE_UNITS.length)) {
            exponent = Math.floorDiv(magnitude, 3) * 3;
        }
        int scale = Math.toIntExact(rounded.scale() + exponent);
        String mantissa = new BigDecimal(rounded.unscaledValue(), scale).stripTrailingZeros().toPlainString();
        if (notation == Notation.CHINESE && exponent >= 0 && exponent % 4 == 0
                && exponent / 4 < CHINESE_UNITS.length) {
            return new Formatted(mantissa, null, CHINESE_UNITS[(int) exponent / 4], exact);
        }
        return new Formatted(mantissa, exponent, "", exact);
    }

    private static String group(String plain) {
        int point = plain.indexOf('.');
        int end = point < 0 ? plain.length() : point;
        int start = plain.charAt(0) == '-' ? 1 : 0;
        StringBuilder out = new StringBuilder(plain.length() + (end - start) / 3);
        out.append(plain, 0, start);
        for (int i = start; i < end; i++) {
            if (i > start && (end - i) % 3 == 0) out.append(',');
            out.append(plain.charAt(i));
        }
        return out.append(plain, end, plain.length()).toString();
    }
}
