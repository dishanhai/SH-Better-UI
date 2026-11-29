// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.internal;

import com.dishanhai.sh_better_ui.kernel.api.live.ActivityService.Kind;
import com.dishanhai.sh_better_ui.kernel.api.live.ActivityService.Priority;

import java.util.ArrayList;
import java.util.List;

/** Pure ranking; the central kernel's measure phase owns the current presentation. */
final class LiveActivityArbiter {
    static final long MIN_DWELL = RustKernel.call("uuk_activity_dwell");
    static final long FAIRNESS_INTERVAL = RustKernel.call("uuk_activity_interval");

    record Candidate(long instance, Priority priority, Kind kind, long waitingSince, long updatedAt, boolean interruptible) {}

    private LiveActivityArbiter() {}

    static List<Candidate> rank(List<Candidate> candidates, long primary, long primarySince, long pinned,
                                boolean interacting, long now) {
        if (candidates.size() < 2) return new ArrayList<>(candidates);
        int[] words = new int[9 + 10 * candidates.size()];
        RustKernel.putLong(words, 0, primary);
        RustKernel.putLong(words, 2, primarySince);
        RustKernel.putLong(words, 4, pinned);
        RustKernel.putLong(words, 6, now);
        words[8] = interacting ? 1 : 0;
        for (int i = 0, row = 9; i < candidates.size(); i++, row += 10) {
            var item = candidates.get(i);
            words[row] = i;
            RustKernel.putLong(words, row + 1, item.instance());
            words[row + 3] = item.priority().ordinal();
            words[row + 4] = item.kind().ordinal();
            RustKernel.putLong(words, row + 5, item.waitingSince());
            RustKernel.putLong(words, row + 7, item.updatedAt());
            words[row + 9] = item.interruptible() ? 1 : 0;
        }
        RustKernel.buffer("uuk_activity_rank", words);
        var ranked = new ArrayList<Candidate>(candidates.size());
        for (int row = 9; row < words.length; row += 10) ranked.add(candidates.get(words[row]));
        return ranked;
    }
}
