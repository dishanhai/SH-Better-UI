// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.internal;

import com.dishanhai.sh_better_ui.kernel.api.UiId;

import java.lang.ref.Reference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Serializes validation and publication, then drains notifications without nested delivery. */
final class MutationCoordinator {
    enum Domain { CONFIG, STATE }

    record Change(Domain domain, UiId key, long generation) {}

    private final CentralScheduler scheduler;
    private final Thread owner = Thread.currentThread();
    private final Consumer<String> diagnostics;
    private final ArrayDeque<Runnable> pending = new ArrayDeque<>();
    private Journal journal;
    private boolean writing;
    private boolean dispatching;

    MutationCoordinator(CentralScheduler scheduler, Consumer<String> diagnostics) {
        this.scheduler = scheduler;
        this.diagnostics = diagnostics;
    }

    <T> T write(Supplier<T> body) {
        scheduler.assertMutationPhase();
        assertOutsideValidation();
        writing = true;
        T result;
        try {
            result = body.get();
        } finally {
            writing = false;
        }
        drain();
        return result;
    }

    void assertOutsideValidation() {
        if (Thread.currentThread() == owner && writing) {
            throw new IllegalStateException("Cannot perform UI side effects during transaction validation");
        }
    }

    /** Must be called before publishing a change, when no more validation can fail. */
    void stage(Set<Change> changes, Runnable notifyListeners) {
        if (changes.isEmpty()) {
            return;
        }
        if (journal == null) journal = new Journal();
        String message;
        try {
            message = journal.stage(changes);
        } finally {
            Reference.reachabilityFence(journal);
        }
        if (message != null) {
            diagnostics.accept(message);
            throw new IllegalStateException(message);
        }
        pending.addLast(notifyListeners);
    }

    private void drain() {
        if (dispatching || pending.isEmpty()) {
            return;
        }
        dispatching = true;
        var activeJournal = journal;
        try {
            Runnable notification;
            while ((notification = pending.pollFirst()) != null) {
                RustKernel.call("journal_next", activeJournal.handle);
                notification.run();
            }
        } finally {
            pending.clear();
            activeJournal.release.clean();
            Reference.reachabilityFence(activeJournal);
            journal = null;
            dispatching = false;
        }
    }

    private static final class Journal {
        private final int handle = (int) RustKernel.call("journal_new");
        private final java.lang.ref.Cleaner.Cleanable release = RustKernel.own(this, "journal_drop", handle);
        private final Map<Change, Integer> indices = new HashMap<>();
        private final List<Change> keys = new ArrayList<>();

        String stage(Set<Change> changes) {
            int[] words = new int[1 + changes.size()];
            words[0] = handle;
            int i = 1;
            for (var change : changes) {
                words[i++] = indices.computeIfAbsent(change, key -> {
                    keys.add(key);
                    return keys.size() - 1;
                });
            }
            int status = RustKernel.buffer("journal_stage", words);
            if (status == 0) return null;
            if (status == -1) return "UI value notification batch limit exceeded";
            var conflict = keys.get(words[status]);
            int[] lineage = new int[keys.size()];
            lineage[0] = handle;
            int count = RustKernel.buffer("journal_lineage", lineage);
            var ancestors = new ArrayList<Change>(count);
            for (int j = 0; j < count; j++) ancestors.add(keys.get(lineage[j]));
            return "Cyclic UI value update " + ancestors + " -> " + conflict;
        }
    }
}
