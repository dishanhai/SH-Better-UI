// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.internal;

import com.dishanhai.sh_better_ui.kernel.api.UIPermission;
import org.joml.Matrix3x2fStack;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

final class NativeHudLifecycleTest {
    // The offscreen fixture has no atlas manager or GPU. These tests exercise actual dispatch,
    // scope and pose restoration, without invoking atlas-backed drawing or claiming game visuals.
    private static GuiGraphicsExtractor poseOnlyFrame() throws ReflectiveOperationException {
        var field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true);
        var owner = (sun.misc.Unsafe) field.get(null);
        var graphics = (GuiGraphicsExtractor) owner.allocateInstance(GuiGraphicsExtractor.class);
        var pose = GuiGraphicsExtractor.class.getDeclaredField("pose"); pose.setAccessible(true);
        pose.set(graphics, new Matrix3x2fStack(16));
        return graphics;
    }

    @Test void removingOneLayerDoesNotBreakOtherLayersOrTheNextFrame() throws Exception {
        try (var f = new NativeDockWindowsTest.Fixture()) {
            var hud = new ClientHud(f.host, null);
            var g = poseOnlyFrame();
            var events = new ArrayList<String>();
            var first = hud.mount(f.module, frame -> { events.add("failed"); throw new IllegalStateException("fixture"); });
            var second = hud.mount(f.module, frame -> events.add("ok"));
            hud.draw(g, 0f, null); hud.draw(g, 1f, null);
            assertEquals(List.of("failed", "ok", "ok"), events);
            first.close(); second.close(); second.close(); hud.draw(g, 1f, null);
            assertEquals(3, events.size());
        }
    }

    @Test void changingLiveHudPermissionStopsAnExistingLayer() throws Exception {
        try (var f = new NativeDockWindowsTest.Fixture()) {
            var hud = new ClientHud(f.host, null);
            var g = poseOnlyFrame();
            var draws = new int[1];
            hud.mount(f.module, frame -> draws[0]++);
            hud.draw(g, 0f, null); assertEquals(1, draws[0]);
            f.host.revokePermission(f.module.descriptor().id(), UIPermission.REGISTER_RENDER_PASS);
            hud.draw(g, 1f, null); assertEquals(1, draws[0]);
        }
    }
}
