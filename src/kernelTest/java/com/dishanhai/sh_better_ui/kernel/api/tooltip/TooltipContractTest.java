// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.tooltip;

import com.dishanhai.sh_better_ui.kernel.api.UiId;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TooltipContractTest {
    @Test
    void exactValueSurvivesDisplayAbbreviation() {
        var original = new BigInteger("-123456789012345678901234567890123456789");
        var value = TooltipNumberFormatter.format(original, TooltipNumberFormatter.Notation.ENGINEERING, 6);
        assertEquals(original.toString(), value.exact());
        assertEquals("-123.457", value.mantissa());
        assertEquals(36L, value.exponent());
    }

    @Test
    void groupingDoesNotDiscardDigits() {
        var value = TooltipNumberFormatter.format(new BigInteger("100000000000000000001"),
                TooltipNumberFormatter.Notation.GROUPED, 3);
        assertEquals("100,000,000,000,000,000,001", value.mantissa());
    }

    @Test
    void scientificNotationOfAThousandDigitsRetainsTheExactValue() {
        var original = BigInteger.TEN.pow(999).add(BigInteger.ONE);
        var value = TooltipNumberFormatter.format(original, TooltipNumberFormatter.Notation.SCIENTIFIC, 7);
        assertEquals("1", value.mantissa());
        assertEquals(999L, value.exponent());
        assertEquals(original, new BigInteger(value.exact()));
    }

    @Test
    void customTypeCanCombineWithBuiltInsAndRespectSpaceAndPreference() {
        var id = UiId.parse("example:structure");
        var types = new TooltipTypes();
        var registered = new TooltipTypes.Type(id, TooltipTypes.Density.ENGINEERING);
        types.register(registered);
        assertSame(registered, types.find(id));
        var semantics = List.of(TooltipTypes.ACTION, registered);
        assertEquals(TooltipTypes.Density.ENGINEERING,
                TooltipTypes.density(semantics, TooltipTypes.Density.ENGINEERING, 300, 180));
        assertEquals(TooltipTypes.Density.STANDARD,
                TooltipTypes.density(semantics, TooltipTypes.Density.ENGINEERING, 130, 180));
        assertEquals(TooltipTypes.Density.MICRO,
                TooltipTypes.density(semantics, TooltipTypes.Density.MICRO, 300, 180));
    }

    @Test
    void choosesTheSideAwayFromRecipeViewerAndKeepsItWhenSpacePermits() {
        var viewport = new TooltipPositionResolver.Rect(4, 4, 312, 172);
        var target = new TooltipPositionResolver.Rect(182, 70, 18, 18);
        var overlay = new TooltipPositionResolver.Rect(215, 4, 101, 172);
        var first = TooltipPositionResolver.resolve(viewport, target, 100, 48, List.of(overlay), null);
        assertEquals(TooltipPositionResolver.Side.LEFT, first.side());
        var next = TooltipPositionResolver.resolve(viewport, target, 98, 52, List.of(), first.side());
        assertEquals(first.side(), next.side());
    }

    @Test
    void boundsFitAnExtremeViewport() {
        var viewport = new TooltipPositionResolver.Rect(3, 3, 66, 28);
        var target = new TooltipPositionResolver.Rect(34, 16, 1, 1);
        var result = TooltipPositionResolver.resolve(viewport, target, 800, 800, List.of(), null);
        assertEquals(viewport, result.bounds());
    }

    @Test
    void updatingValueKeepsTheAnimationAndLosingTheTargetExits() {
        var session = new TooltipLifecycle();
        assertEquals(TooltipLifecycle.Phase.PENDING, session.show("metric", 1, 0, 50, 100).phase());
        assertEquals(TooltipLifecycle.Phase.ENTERING, session.show("metric", 1, 50, 50, 100).phase());
        assertEquals(TooltipLifecycle.Phase.UPDATING, session.show("metric", 2, 80, 50, 100).phase());
        assertEquals(.3f, session.show("metric", 2, 80, 50, 100).opacity(), .001f);
        assertEquals(TooltipLifecycle.Phase.EXITING, session.hide(80, 100).phase());
        assertEquals(.3f, session.show("neighbor", 3, 80, 50, 100).opacity(), .001f);
    }
}
