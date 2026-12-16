// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.tooltip;

import com.dishanhai.sh_better_ui.kernel.api.UiId;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Built-in semantic types. Consumers may register namespaced types and combine them per request. */
public final class TooltipTypes {
    public enum Density { MICRO, LIGHT, STANDARD, ENGINEERING }
    public record Type(UiId id, Density density) {}

    private final Map<UiId, Type> entries = new LinkedHashMap<>();

    public static final Type MICRO = builtin("micro", Density.MICRO);
    public static final Type ACTION = builtin("action", Density.LIGHT);
    public static final Type VALUE = builtin("value", Density.STANDARD);
    public static final Type STATUS = builtin("status", Density.STANDARD);
    public static final Type DIAGNOSTIC = builtin("diagnostic", Density.STANDARD);
    public static final Type ITEM = builtin("item", Density.LIGHT);
    public static final Type ARCHIVE = builtin("archive", Density.ENGINEERING);
    public static final Type TECHNOLOGY = builtin("technology", Density.STANDARD);
    public static final Type TELEMETRY = builtin("telemetry", Density.STANDARD);

    public TooltipTypes() {
        List.of(MICRO, ACTION, VALUE, STATUS, DIAGNOSTIC, ITEM, ARCHIVE, TECHNOLOGY, TELEMETRY)
                .forEach(this::register);
    }

    public void register(Type type) {
        if (entries.putIfAbsent(type.id(), type) != null) {
            throw new IllegalArgumentException("Tooltip type already registered: " + type.id());
        }
    }

    public Type find(UiId id) {
        return entries.get(id);
    }

    public static Density density(List<Type> types, Density ceiling, int availableWidth, int availableHeight) {
        if (availableWidth < 220 || availableHeight < 120) ceiling = lighter(ceiling, Density.STANDARD);
        if (availableWidth < 90 || availableHeight < 52) ceiling = lighter(ceiling, Density.LIGHT);
        Density preferred = Density.MICRO;
        for (Type type : types) {
            if (type.density().compareTo(preferred) > 0) preferred = type.density();
        }
        return lighter(preferred, ceiling);
    }

    private static Density lighter(Density first, Density second) {
        return first.compareTo(second) <= 0 ? first : second;
    }

    private static Type builtin(String name, Density density) {
        return new Type(new UiId("uuk", name), density);
    }
}
