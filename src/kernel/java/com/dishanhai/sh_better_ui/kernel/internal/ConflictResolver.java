// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.internal;

import com.dishanhai.sh_better_ui.kernel.api.ConflictPolicy;
import com.dishanhai.sh_better_ui.kernel.api.ModuleDescriptor.ResourceClaim;
import com.dishanhai.sh_better_ui.kernel.api.ModuleDescriptor.ResourceKind;
import com.dishanhai.sh_better_ui.kernel.api.ScopeKind;
import com.dishanhai.sh_better_ui.kernel.api.UiId;
import java.util.EnumSet;
import java.util.Map;

final class ConflictResolver {
    private static final Map<ResourceKind, EnumSet<ConflictPolicy>> POLICIES =
            RustKernel.rules("resource_policies", ResourceKind.class, ConflictPolicy.class);
    private ConflictResolver() {}

    record SlotKey(ResourceKind kind, UiId id, long generation) {}

    static void validate(ResourceKind kind, ConflictPolicy policy) {
        if (!POLICIES.get(kind).contains(policy)) {
            throw new IllegalArgumentException("UI resource " + kind + " does not support " + policy);
        }
    }

    static SlotKey slot(ResourceClaim claim, ScopeLifecycle.Scope target, boolean legacy) {
        return switch (claim.kind()) {
            case KEYBOARD_FOCUS, MODAL_LAYER -> {
                ScopeLifecycle.Scope screen = target;
                while (screen != null && screen.kind() != ScopeKind.SCREEN) {
                    screen = screen.parent();
                }
                if (screen == null && !legacy) {
                    throw new IllegalArgumentException(claim.kind() + " requires a Screen scope");
                }
                yield screen == null ? new SlotKey(claim.kind(), claim.id(), 0)
                        : new SlotKey(claim.kind(), null, screen.generation());
            }
            case POINTER_CAPTURE -> new SlotKey(claim.kind(), null, 0);
            case RENDER_TARGET, TEXTURE_RESOURCE -> new SlotKey(claim.kind(), claim.id(), 0);
            case LAYOUT_MUTATION -> new SlotKey(claim.kind(), null, target.generation());
            case ANIMATION_PROPERTY, EVENT_SUBSCRIPTION -> new SlotKey(claim.kind(), claim.id(), target.generation());
        };
    }

    enum Admission { ACTIVATE, REPLACE, QUEUE, RENEW }

    static Admission admit(ResourceClaim claim, ConflictPolicy policy, int active, int waiting,
                           int heldPriority, int priority, boolean sameOwner, boolean sameTarget, boolean allShared) {
        int result = (int) RustKernel.call("lease_admit", policy.ordinal(), active, waiting, heldPriority, priority,
                sameOwner ? 1 : 0, sameTarget ? 1 : 0, allShared ? 1 : 0);
        return switch (result) {
            case 0 -> Admission.ACTIVATE;
            case 1 -> Admission.REPLACE;
            case 2 -> Admission.QUEUE;
            case 3 -> Admission.RENEW;
            case -1 -> throw new IllegalStateException("UI resource replacement lost priority: " + claim);
            case -2 -> throw new IllegalStateException("UI resource wait queue is full: " + claim);
            case -3 -> throw new IllegalStateException("Only the active animation owner can retarget " + claim);
            case -4 -> throw new IllegalStateException("UI resource has no shared slot: " + claim);
            case -5 -> throw new IllegalStateException("UI resource is held: " + claim);
            default -> throw new IllegalStateException("Unknown UUK lease admission " + result);
        };
    }
}
