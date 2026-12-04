// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel;

import com.dishanhai.sh_better_ui.kernel.api.search.FacetedSearch;
import com.dishanhai.sh_better_ui.kernel.api.search.FacetedSearch.Entry;
import com.dishanhai.sh_better_ui.kernel.api.search.FacetedSearch.Facet;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FacetedSearchTest {
    @Test void repeatedPreviewsAndConflictsLeaveTheCatalogSnapshotIntact() {
        var department = new Facet("department", "stellar");
        var category = new Facet("category", "collector");
        var missing = new Facet("category", "legacy");
        var entries = IntStream.range(0, 12_000).mapToObj(i -> new Entry<>(i,
                i % 4 == 0 ? Set.of(department, category) : i % 2 == 0 ? Set.of(department) : Set.<Facet>of())).toList();
        var catalog = new FacetedSearch<>(entries);
        for (int i = 0; i < 12; i++) {
            assertEquals(3_000, catalog.results(Set.of(department, category)).size());
            assertEquals(List.of(), catalog.results(Set.of(department, missing)));
            assertEquals(3_000, catalog.counts(Set.of(department, missing)).get(category));
        }
        assertEquals(entries.size(), catalog.results(Set.of()).size());
    }

    @Test void unionsCandidatesWithinOneDimensionAndIntersectsOtherDimensions() {
        var stellars = new Facet("department", "stellar");
        var resources = new Facet("department", "resources");
        var certified = new Facet("certification", "verified");
        var search = new FacetedSearch<>(List.of(new Entry<>("harvester", Set.of(stellars, certified)),
                new Entry<>("collector", Set.of(resources)), new Entry<>("relay", Set.of(certified))));
        assertEquals(List.of("harvester", "collector"), search.results(Set.of(stellars, resources)));
        assertEquals(List.of("harvester"), search.results(Set.of(stellars, resources, certified)));
        assertEquals(List.of(), search.results(Set.of(resources, certified)));
        var counts = search.counts(Set.of(resources, certified));
        assertEquals(1, counts.get(stellars));
        assertEquals(0, counts.get(resources));
        assertEquals(0, counts.get(certified));
    }
}
