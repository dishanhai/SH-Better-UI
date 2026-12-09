// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.internal;

import com.dishanhai.sh_better_ui.client.lyrics.LyricClient;
import com.dishanhai.sh_better_ui.kernel.api.*;
import net.minecraft.client.Minecraft;
import java.util.Set;

/** Isolated Link-MC HUD layer. No registration, draw pass or local source access while switched off. */
public final class NativeLyricHud implements UIModule {
    private static NativeLyricHud active;
    private ModuleContext module;
    private AutoCloseable layer;

    static ModuleDiscovery.Candidate candidate() {
        return new ModuleDiscovery.Candidate("sh_better_ui", NativeLyricHud.class.getName(),
                new NativeLyricHud(), Set.of(UIPermission.REGISTER_RENDER_PASS), false, true);
    }

    @Override public ModuleDescriptor descriptor() {
        return ModuleDescriptor.builder().id(UiId.parse("sh_better_ui:link_mc_lyrics_hud"))
                .version(new UiVersion(1, 0, 0)).initializationPhase(ModuleDescriptor.InitializationPhase.EXTENSION)
                .requiredCapability(UIApis.NATIVE_HUD, VersionRange.ANY)
                .requestPermission(UIPermission.REGISTER_RENDER_PASS).build();
    }

    @Override public void register(ModuleContext context) {}
    @Override public void start(ModuleContext context) { module = context; active = this; }
    @Override public void stop(ModuleContext context) {
        if (active == this) active = null;
        try { closeLayer(); } finally { module = null; }
    }

    /** Called by the native tick and logout handlers, on the client thread. */
    public static void update(boolean enabled) {
        var binding = active;
        if (binding == null) return;
        if (!enabled) binding.closeLayer();
        else if (binding.layer == null) {
            var module = binding.module;
            if (!module.scope().isOpen() ||
                    !module.engine().permissions().check(new PermissionRequest(UIPermission.REGISTER_RENDER_PASS, module.scope())).allowed()) return;
            binding.layer = module.engine().require(UIApis.HUD).mount(module,
                    frame -> LyricClient.renderHud(Minecraft.getInstance(), frame.graphics()));
        }
    }

    private void closeLayer() {
        var mounted = layer;
        layer = null;
        if (mounted == null) return;
        try { mounted.close(); }
        catch (RuntimeException failure) { throw failure; }
        catch (Exception failure) { throw new IllegalStateException("Could not unmount the lyric HUD", failure); }
    }
}
