// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.internal;

import com.dishanhai.sh_better_ui.kernel.api.EngineState;
import com.dishanhai.sh_better_ui.kernel.api.LifecycleSnapshot;
import com.dishanhai.sh_better_ui.kernel.api.ModuleLifecycle;
import com.dishanhai.sh_better_ui.kernel.api.UILifecycle;
import com.dishanhai.sh_better_ui.kernel.api.UiId;

import java.util.ArrayDeque;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** The owner thread writes transitions. Diagnostic reads take a consistent snapshot. */
final class EngineLifecycle implements UILifecycle {
    private static final int MAX_DIAGNOSTICS = 256;
    private static final Map<EngineState, EnumSet<EngineState>> ENGINE_TRANSITIONS =
            RustKernel.rules("engine_transitions", EngineState.class, EngineState.class);
    private static final Map<ModuleLifecycle, EnumSet<ModuleLifecycle>> MODULE_TRANSITIONS =
            RustKernel.rules("module_transitions", ModuleLifecycle.class, ModuleLifecycle.class);
    private volatile EngineState state = EngineState.NEW;
    private final Map<UiId, ModuleLifecycle> modules = new TreeMap<>();
    private final ArrayDeque<String> diagnostics = new ArrayDeque<>();

    @Override
    public EngineState state() {
        return state;
    }

    @Override
    public synchronized LifecycleSnapshot snapshot() {
        return new LifecycleSnapshot(state, modules, List.copyOf(diagnostics));
    }

    synchronized void transition(EngineState next) {
        if (!ENGINE_TRANSITIONS.get(state).contains(next)) {
            throw new IllegalStateException("Invalid UI engine transition " + state + " -> " + next);
        }
        state = next;
    }

    synchronized void discover(UiId module) {
        if (modules.putIfAbsent(module, ModuleLifecycle.DISCOVERED) != null) {
            throw new IllegalStateException("UI module is already discovered: " + module);
        }
    }

    synchronized ModuleLifecycle module(UiId id) {
        return modules.get(id);
    }

    synchronized void transition(UiId id, ModuleLifecycle next) {
        ModuleLifecycle current = modules.get(id);
        if (!MODULE_TRANSITIONS.get(current).contains(next)) {
            throw new IllegalStateException("Invalid UI module transition for " + id + ": " + current + " -> " + next);
        }
        modules.put(id, next);
    }

    synchronized void diagnostic(String diagnostic) {
        if (diagnostics.size() == MAX_DIAGNOSTICS) {
            diagnostics.removeFirst();
        }
        diagnostics.addLast(diagnostic);
    }
}
