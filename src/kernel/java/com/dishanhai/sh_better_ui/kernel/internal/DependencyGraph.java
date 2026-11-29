// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.internal;

import com.dishanhai.sh_better_ui.kernel.api.CapabilityDescriptor;
import com.dishanhai.sh_better_ui.kernel.api.CapabilityKey;
import com.dishanhai.sh_better_ui.kernel.api.UiId;
import com.dishanhai.sh_better_ui.kernel.api.VersionRange;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Stable bootstrap order and the dependencies required during initialization. */
final class DependencyGraph {
    private DependencyGraph() {
    }

    record Plan(List<ModuleDiscovery.Module> order, Map<UiId, Set<UiId>> requiredDependencies,
                List<String> diagnostics) {}

    private record Edge(UiId consumer, UiId provider, String requirement) {}

    static final class Rejected extends IllegalArgumentException {
        private final Set<UiId> affected;

        Rejected(String message, Set<UiId> affected) {
            super(message);
            this.affected = Set.copyOf(affected);
        }

        Set<UiId> affected() { return affected; }
    }

    static Plan resolve(List<ModuleDiscovery.Module> discovered) {
        var modules = new TreeMap<UiId, ModuleDiscovery.Module>();
        var edges = new TreeMap<UiId, Set<UiId>>();
        for (var module : discovered) {
            modules.put(module.id(), module);
            edges.put(module.id(), new TreeSet<>());
        }
        var capabilities = CapabilityIndex.fromModules(discovered);
        var optional = new ArrayList<Edge>();
        var diagnostics = new ArrayList<String>();
        for (var consumer : modules.values()) {
            var descriptor = consumer.descriptor();
            for (UiId conflict : new TreeSet<>(descriptor.conflicts())) {
                if (modules.containsKey(conflict)) {
                    throw new Rejected("Conflicting UI modules: " + consumer.id() + " and " + conflict,
                            Set.copyOf(List.of(consumer.id(), conflict)));
                }
            }
            new TreeMap<>(descriptor.dependencies()).forEach((id, dependency) -> {
                var provider = modules.get(id);
                boolean compatible = provider != null && eligible(consumer, provider)
                        && dependency.versions().contains(provider.descriptor().version());
                require(consumer.id(), compatible ? id : null, "module " + id + " " + dependency.versions(),
                        dependency.required(), edges, optional, diagnostics);
            });
            resolveCapabilities(consumer, descriptor.requiredCapabilities(), true, capabilities, modules,
                    edges, optional, diagnostics);
            resolveCapabilities(consumer, descriptor.optionalCapabilities(), false, capabilities, modules,
                    edges, optional, diagnostics);
        }
        var required = new TreeMap<UiId, Set<UiId>>();
        edges.forEach((module, providers) -> required.put(module, Set.copyOf(providers)));
        var order = order(List.copyOf(modules.values()), edges, optional, diagnostics);
        return new Plan(order, Map.copyOf(required), List.copyOf(diagnostics));
    }

    private static boolean eligible(ModuleDiscovery.Module consumer, ModuleDiscovery.Module provider) {
        return !consumer.id().equals(provider.id()) && provider.descriptor().initializationPhase()
                .compareTo(consumer.descriptor().initializationPhase()) <= 0;
    }

    static List<UiId> stopOrder(UiId target, List<ModuleDiscovery.Module> running, CapabilityIndex available) {
        var indices = new HashMap<UiId, Integer>();
        for (int i = 0; i < running.size(); i++) indices.put(running.get(i).id(), i);
        var packed = IntStream.builder();
        packed.add(running.size()).add(indices.get(target));
        for (var module : running) {
            var descriptor = module.descriptor();
            var dependencies = descriptor.dependencies().entrySet().stream().filter(entry -> entry.getValue().required())
                    .map(Map.Entry::getKey).filter(indices::containsKey).mapToInt(indices::get).toArray();
            packed.add(dependencies.length).add(descriptor.requiredCapabilities().size());
            for (int provider : dependencies) packed.add(provider);
            for (var requirement : descriptor.requiredCapabilities().entrySet()) {
                var providers = available.offers(requirement.getKey()).stream()
                        .filter(offer -> requirement.getValue().contains(offer.version()))
                        .map(CapabilityDescriptor::provider).filter(indices::containsKey).mapToInt(indices::get)
                        .filter(index -> eligible(module, running.get(index))).toArray();
                packed.add(providers.length);
                for (int provider : providers) packed.add(provider);
            }
        }
        var words = packed.build().toArray();
        int count = RustKernel.buffer("graph_stop_order", words);
        if (count <= 0) throw new IllegalStateException("Invalid UUK module withdrawal plan");
        var removed = new ArrayList<UiId>(count);
        for (int i = 0; i < count; i++) removed.add(running.get(words[i]).id());
        return removed;
    }

    private static void resolveCapabilities(ModuleDiscovery.Module consumer,
                                            Map<CapabilityKey, VersionRange> requirements, boolean required,
                                            CapabilityIndex capabilities, Map<UiId, ModuleDiscovery.Module> modules,
                                            Map<UiId, Set<UiId>> edges, List<Edge> optional, List<String> diagnostics) {
        new TreeMap<>(requirements).forEach((key, range) -> {
            var offer = capabilities.select(key, range, provider -> eligible(consumer, modules.get(provider)));
            require(consumer.id(), offer == null ? null : offer.provider(), "capability " + key.id() + " " + range,
                    required, edges, optional, diagnostics);
        });
    }

    private static void require(UiId consumer, UiId provider, String requirement, boolean required,
                                Map<UiId, Set<UiId>> edges, List<Edge> optional, List<String> diagnostics) {
        if (provider == null) {
            if (required) {
                throw new Rejected(consumer + " has no compatible required " + requirement, Set.of(consumer));
            }
            diagnostics.add(consumer + " has no compatible optional " + requirement);
        } else if (required) {
            edges.get(consumer).add(provider);
        } else {
            optional.add(new Edge(consumer, provider, requirement));
        }
    }

    private static List<ModuleDiscovery.Module> order(List<ModuleDiscovery.Module> modules,
            Map<UiId, Set<UiId>> edges, List<Edge> optional, List<String> diagnostics) {
        int nodes = modules.size();
        int requiredEdges = edges.values().stream().mapToInt(Set::size).reduce(0, Math::addExact);
        int pairs = Math.addExact(requiredEdges, optional.size());
        int[] words = new int[Math.addExact(Math.addExact(3, nodes), Math.multiplyExact(2, pairs))];
        words[0] = nodes;
        words[1] = requiredEdges;
        words[2] = optional.size();
        int cursor = 3;
        var indices = new HashMap<UiId, Integer>();
        for (int i = 0; i < nodes; i++) {
            var module = modules.get(i);
            indices.put(module.id(), i);
            words[cursor++] = module.descriptor().initializationPhase().ordinal();
        }
        for (var entry : edges.entrySet()) {
            for (UiId provider : entry.getValue()) {
                words[cursor++] = indices.get(entry.getKey());
                words[cursor++] = indices.get(provider);
            }
        }
        for (var edge : optional) {
            words[cursor++] = indices.get(edge.consumer());
            words[cursor++] = indices.get(edge.provider());
        }

        int cycleLength = RustKernel.buffer("graph_resolve", words);
        if (cycleLength < 0) throw new IllegalStateException("Invalid UUK dependency graph buffer");
        if (cycleLength > 0) {
            var path = new ArrayList<UiId>(cycleLength);
            for (int i = 0; i < cycleLength; i++) path.add(modules.get(words[i]).id());
            throw new Rejected("UI module dependency cycle: "
                    + path.stream().map(UiId::toString).collect(Collectors.joining(" -> ")), new HashSet<>(path));
        }
        var sorted = new ArrayList<ModuleDiscovery.Module>(nodes);
        for (int i = 0; i < nodes; i++) sorted.add(modules.get(words[i]));
        for (int i = 0; i < optional.size(); i++) {
            if (words[nodes + i] != 0) {
                var edge = optional.get(i);
                diagnostics.add(edge.consumer() + " skipped optional " + edge.requirement() + " to avoid a cycle");
            }
        }
        return List.copyOf(sorted);
    }
}
