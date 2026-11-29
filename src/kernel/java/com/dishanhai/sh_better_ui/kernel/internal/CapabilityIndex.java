// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.internal;

import com.dishanhai.sh_better_ui.kernel.api.*;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

/** An immutable index of offers from one set of modules. */
final class CapabilityIndex implements CapabilityResolver {
    private final List<CapabilityDescriptor> available;
    private final Map<CapabilityKey, List<CapabilityDescriptor>> byKey;

    CapabilityIndex(Collection<CapabilityDescriptor> offers) {
        available = order(List.copyOf(offers));
        var index = new HashMap<CapabilityKey, List<CapabilityDescriptor>>();
        for (var offer : available) {
            index.computeIfAbsent(offer.key(), key -> new ArrayList<>()).add(offer);
        }
        index.replaceAll((key, providers) -> List.copyOf(providers));
        byKey = Map.copyOf(index);
    }

    private static List<CapabilityDescriptor> order(List<CapabilityDescriptor> offers) {
        if (offers.size() < 2) return offers;
        var ids = new TreeMap<UiId, Integer>();
        for (var offer : offers) {
            ids.put(offer.key().id(), 0);
            ids.put(offer.provider(), 0);
        }
        int index = 0;
        for (var entry : ids.entrySet()) entry.setValue(index++);
        int[] words = new int[Math.multiplyExact(7, offers.size())];
        int cursor = 0;
        for (var offer : offers) {
            words[cursor++] = ids.get(offer.key().id());
            words[cursor++] = offer.fallback() ? 1 : 0;
            words[cursor++] = offer.priority();
            words[cursor++] = offer.version().major();
            words[cursor++] = offer.version().minor();
            words[cursor++] = offer.version().patch();
            words[cursor++] = ids.get(offer.provider());
        }
        if (RustKernel.buffer("registry_order_offers", words) != offers.size()) {
            throw new IllegalStateException("Invalid UUK capability index");
        }
        var ordered = new ArrayList<CapabilityDescriptor>(offers.size());
        for (int i = 0; i < offers.size(); i++) ordered.add(offers.get(words[i]));
        return List.copyOf(ordered);
    }

    static CapabilityIndex fromModules(Collection<ModuleDiscovery.Module> modules) {
        var offers = new ArrayList<CapabilityDescriptor>();
        for (var module : modules) {
            module.descriptor().providedCapabilities().forEach((key, offer) -> offers.add(
                    new CapabilityDescriptor(key, offer.version(), module.id(), offer.priority(), offer.fallback())));
        }
        return new CapabilityIndex(offers);
    }

    @Override
    public CapabilityStatus status(CapabilityKey key) {
        var offers = byKey.get(Objects.requireNonNull(key, "key"));
        if (offers == null) {
            return CapabilityStatus.UNAVAILABLE;
        }
        return offers.get(0).fallback() ? CapabilityStatus.DEGRADED : CapabilityStatus.AVAILABLE;
    }

    @Override
    public List<CapabilityDescriptor> available() {
        return available;
    }

    @Override
    public CapabilityResolution resolve(CapabilityRequest request) {
        var selected = new HashMap<CapabilityKey, CapabilityDescriptor>();
        var requiredMissing = new HashSet<CapabilityKey>();
        var optionalMissing = new HashSet<CapabilityKey>();
        collect(request.required(), selected, requiredMissing);
        collect(request.optional(), selected, optionalMissing);
        return new CapabilityResolution(selected, requiredMissing, optionalMissing);
    }

    List<CapabilityDescriptor> offers(CapabilityKey key) {
        return byKey.getOrDefault(key, List.of());
    }

    CapabilityDescriptor select(CapabilityKey key, VersionRange versions, Predicate<UiId> eligible) {
        for (var offer : offers(key)) {
            if (versions.contains(offer.version()) && eligible.test(offer.provider())) {
                return offer;
            }
        }
        return null;
    }

    private void collect(Map<CapabilityKey, VersionRange> requirements,
                         Map<CapabilityKey, CapabilityDescriptor> selected, Set<CapabilityKey> missing) {
        requirements.forEach((key, range) -> {
            var offer = select(key, range, provider -> true);
            if (offer == null) {
                missing.add(key);
            } else {
                selected.put(key, offer);
            }
        });
    }
}
