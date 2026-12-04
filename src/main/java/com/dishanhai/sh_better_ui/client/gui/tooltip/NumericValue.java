// Author: dishanhai
package com.dishanhai.sh_better_ui.client.gui.tooltip;

import com.dishanhai.sh_better_ui.kernel.api.tooltip.TooltipNumberFormatter;
import com.dishanhai.sh_better_ui.kernel.api.tooltip.TooltipNumberFormatter.Formatted;
import com.dishanhai.sh_better_ui.kernel.api.tooltip.TooltipNumberFormatter.Notation;
import com.dishanhai.sh_better_ui.kernel.api.tooltip.TooltipTheme;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

import java.math.BigInteger;
import java.util.List;

/** A localized label and unit surround a separate, tabular, arbitrary-precision readout. */
public record NumericValue(Component label, Formatted number, Component unit) implements TooltipContent.Block {
    public static NumericValue measured(Component label, BigInteger value, Component unit) {
        Notation notation = value.bitLength() > 110 ? Notation.ENGINEERING : Notation.GROUPED;
        return new NumericValue(label, TooltipNumberFormatter.format(value, notation, 10), unit);
    }

    public String exact() {
        return number.exact();
    }

    @Override
    public void layout(Font font, TooltipTheme theme, int width, List<TooltipContent.Row> output) {
        new TooltipContent.Text(label, TooltipContent.Role.LABEL).layout(font, theme, width, output);
        int cell = 0;
        for (char digit : "0123456789,-.".toCharArray()) cell = Math.max(cell, font.width(String.valueOf(digit)));
        int cellWidth = Math.max(1, cell);
        String digits = number.mantissa();
        String exponent = number.exponent() == null ? "" : "×10";
        String power = number.exponent() == null ? "" : number.exponent().toString();
        Component suffix = Component.literal(number.scaleUnit()).append(unit);
        int suffixWidth = font.width(suffix);
        int trail = font.width(exponent) + font.width(power) + (suffixWidth == 0 ? 0 : 3 + suffixWidth);
        int maxCells = Math.max(1, width / cellWidth);
        int ascent = font.lineHeight - 2;
        for (int first = 0; first < digits.length(); first += maxCells) {
            String run = digits.substring(first, Math.min(digits.length(), first + maxCells));
            int w = run.length() * cellWidth;
            boolean last = first + run.length() == digits.length();
            boolean fitsSuffix = last && w + trail <= width;
            output.add(new TooltipContent.Row(w + (fitsSuffix ? trail : 0), ascent + (fitsSuffix && !power.isEmpty() ? 2 : 0),
                    2, (g, f, x, baseline, opacity) -> {
                int color = TooltipSurface.opacity(theme.title(), opacity);
                for (int i = 0; i < run.length(); i++) {
                    String glyph = run.substring(i, i + 1);
                    g.drawString(f, glyph, x + i * cellWidth + (cellWidth - f.width(glyph)) / 2,
                            baseline - ascent, color, false);
                }
                if (fitsSuffix) drawSuffix(g, f, x + w, baseline, ascent, exponent, power, suffix,
                        TooltipSurface.opacity(theme.secondary(), opacity));
            }));
            if (last && !fitsSuffix && trail > 0) {
                output.add(new TooltipContent.Row(trail, ascent + 2, 2,
                        (g, f, x, baseline, opacity) -> drawSuffix(g, f, x, baseline, ascent, exponent, power,
                                suffix, TooltipSurface.opacity(theme.secondary(), opacity))));
            }
        }
    }

    private static void drawSuffix(net.minecraft.client.gui.GuiGraphics g, Font f, int x, int baseline, int ascent,
                                   String exponent, String power, Component suffix, int color) {
        g.drawString(f, exponent, x, baseline - ascent, color, false);
        int powerX = x + f.width(exponent);
        g.drawString(f, power, powerX, baseline - ascent - 2, color, false);
        if (f.width(suffix) > 0) g.drawString(f, suffix, powerX + f.width(power) + 3, baseline - ascent, color, false);
    }
}
