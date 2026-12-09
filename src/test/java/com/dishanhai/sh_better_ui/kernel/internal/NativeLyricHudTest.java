// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.internal;

import com.dishanhai.sh_better_ui.kernel.api.*;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

final class NativeLyricHudTest {
    @Test void scopedNativeRegistrationIsOptInIdempotentAndReleasedOnHostClose() {
        var calls = new ArrayList<String>();
        HudService hud = (module, draw) -> {
            calls.add("+" + module.descriptor().id());
            return () -> calls.add("-");
        };
        try (var host = new KernelHost(ModuleDescriptor.Platform.FORGE_1_20_1, new EnginePublication())) {
            host.startNative(List.of(BuiltinService.candidate(UIApis.HUD, hud, UIApis.NATIVE_HUD), NativeLyricHud.candidate()));
            NativeLyricHud.update(false); assertTrue(calls.isEmpty());
            NativeLyricHud.update(true); NativeLyricHud.update(true);
            assertEquals(List.of("+sh_better_ui:link_mc_lyrics_hud"), calls);
            NativeLyricHud.update(false); NativeLyricHud.update(false); NativeLyricHud.update(true);
            assertEquals(3, calls.size());
        }
        NativeLyricHud.update(true);
        assertEquals(List.of("+sh_better_ui:link_mc_lyrics_hud","-","+sh_better_ui:link_mc_lyrics_hud","-"), calls);
    }
}
