// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.search;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Immutable candidate snapshot. Selection state belongs to the view. */
public final class FacetedSearch<T> {
    public record Facet(String dimension, String value) {
        public Facet {
            Objects.requireNonNull(dimension);
            Objects.requireNonNull(value);
        }
    }

    public record Entry<T>(T value, Set<Facet> facets) {
        public Entry {
            Objects.requireNonNull(value);
            facets = Set.copyOf(facets);
        }
    }

    private final List<Entry<T>> entries;

    public FacetedSearch(Collection<Entry<T>> entries) {
        this.entries = List.copyOf(entries);
    }

    /** Within a dimension any selected value matches. Across dimensions every constraint must match. */
    public List<T> results(Set<Facet> selected) {
        var constraints = group(selected);
        return entries.stream().filter(entry -> matches(entry, constraints, null)).map(Entry::value).toList();
    }

    /** Each count applies the other dimensions and asks how many rows have this candidate. */
    public Map<Facet, Integer> counts(Set<Facet> selected) {
        var constraints = group(selected);
        var counts = new LinkedHashMap<Facet, Integer>();
        for (var entry : entries) for (var facet : entry.facets()) {
            counts.merge(facet, matches(entry, constraints, facet.dimension()) ? 1 : 0, Integer::sum);
        }
        return counts;
    }

    private static Map<String, Set<Facet>> group(Set<Facet> selected) {
        var groups = new LinkedHashMap<String, Set<Facet>>();
        for (var facet : selected) groups.computeIfAbsent(facet.dimension(), key -> new LinkedHashSet<>()).add(facet);
        return groups;
    }

    private static boolean matches(Entry<?> entry, Map<String, Set<Facet>> constraints, String ignored) {
        for (var group : constraints.entrySet()) {
            if (group.getKey().equals(ignored)) continue;
            if (group.getValue().stream().noneMatch(entry.facets()::contains)) return false;
        }
        return true;
    }
}
