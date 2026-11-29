// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.internal;

import com.dishanhai.sh_better_ui.kernel.api.*;
import com.dishanhai.sh_better_ui.kernel.api.live.ActivityService;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RustKernelContractTest {
    @Test
    void javaEnumsHaveTheLayoutExpectedByThePackagedRustImage() {
        assertEquals(1, RustKernel.call("uuk_abi"));
        abi(EngineState.class, "NEW DISCOVERING REGISTERING RESOLVING INITIALIZING READY RUNNING STOPPING TERMINATED FAILED");
        abi(ModuleLifecycle.class, "DISCOVERED REGISTERING REGISTERED STARTING RUNNING STOPPING TERMINATED FAILED BLOCKED");
        abi(ScopeKind.class, "ENGINE MODULE CLIENT_SESSION SCREEN UI_TREE COMPONENT RESOURCE_RELOAD SERVER_SESSION");
        abi(ConfigLayer.class, "ENGINE_DEFAULTS MODULE_DEFAULTS RESOURCE_THEME USER_GLOBAL SCREEN COMPONENT RUNTIME_OVERRIDE");
        abi(ConflictPolicy.class, "REJECT REPLACE QUEUE MERGE RETARGET COEXIST");
        abi(ModuleDescriptor.ResourceKind.class,
                "KEYBOARD_FOCUS POINTER_CAPTURE ANIMATION_PROPERTY LAYOUT_MUTATION MODAL_LAYER RENDER_TARGET TEXTURE_RESOURCE EVENT_SUBSCRIPTION");
        abi(RegistrationConflictPolicy.class, "REJECT KEEP_EXISTING REPLACE_IF_ALLOWED SELECT_BY_PRIORITY");
        abi(ServiceDescriptor.Visibility.class, "PUBLIC MODULE_PRIVATE KERNEL_PRIVATE");
        abi(PermissionDecision.class, "GRANTED NO_MODULE_CONTEXT INVALID_SCOPE CLOSED_SCOPE MISSING_GRANT OUTSIDE_GRANT");
        abi(UIPermission.class, "REGISTER_SERVICE REPLACE_SERVICE MODIFY_GLOBAL_CONFIG MODIFY_FOREIGN_SCOPE CAPTURE_INPUT "
                + "BLOCK_VANILLA_INPUT REGISTER_RENDER_PASS ACCESS_INTERNAL_DIAGNOSTICS MODIFY_GLOBAL_THEME PUBLISH_CRITICAL_ACTIVITY");
        abi(UIDirtyFlag.class, "STYLE MEASURE LAYOUT TRANSFORM HIT_TEST PAINT ACCESSIBILITY");
        abi(UIPriority.class, "CRITICAL USER_INTERACTION ANIMATION NORMAL BACKGROUND");
        abi(UIEventPhase.class, "CAPTURE TARGET BUBBLE");
        abi(ActivityService.Priority.class, "BACKGROUND LOW NORMAL HIGH CRITICAL");
        abi(ActivityService.Kind.class, "ACTIVITY NOTIFICATION REMOTE");
    }

    private static <E extends Enum<E>> void abi(Class<E> type, String order) {
        assertEquals(order, Arrays.stream(type.getEnumConstants()).map(Enum::name)
                .collect(Collectors.joining(" ")), type.getSimpleName());
    }
}
