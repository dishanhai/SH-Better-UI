// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.internal;

import com.dishanhai.sh_better_ui.kernel.api.NativeInput;
import com.dishanhai.sh_better_ui.kernel.api.RenderService;
import com.dishanhai.sh_better_ui.kernel.api.UIPermission;
import com.dishanhai.sh_better_ui.kernel.api.dock.WindowContent;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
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

    @Test void normalPolicyChangeClosesDockAndIgnoresUnrelatedPermissions() throws Exception {
        try (var f = new NativeDockWindowsTest.Fixture()) {
            var w = f.window();
            f.host.restrictPermission(f.module.descriptor().id(), UIPermission.CAPTURE_INPUT, f.tree);
            assertTrue(w.isOpen());
            f.host.revokePermission(f.module.descriptor().id(), UIPermission.CAPTURE_INPUT);
            assertFalse(w.isOpen());
            w.close();
        }
    }

    @Test void focusAndOwnershipAreRestoredEvenIfTheClosingExtensionFails() throws Exception {
        try (var f = new NativeDockWindowsTest.Fixture()) {
            var parent = Button.builder(Component.literal("Parent"), ignored -> {}).build();
            f.screen.addParentControl(parent); f.screen.setFocused(parent);
            var inputs = new int[1]; var closed = new int[1];
            var w = f.window(new WindowContent() {
                @Override public void render(RenderService.Context draw, View view) {}
                @Override public Response input(NativeInput event, View view) { inputs[0]++; return Response.CAPTURE; }
                @Override public void captureCancelled() { throw new IllegalStateException("fixture cancel"); }
                @Override public void focusChanged(boolean focused) { if (!focused) throw new IllegalStateException("fixture blur"); }
                @Override public void close() { closed[0]++; }
            });
            w.floatAt(60, 70); f.prepare();
            assertTrue(f.dock.input(f.screen, NativeDockWindowsTest.pointer(NativeInput.PointerAction.PRESS, 100, 120)));
            f.host.revokePermission(f.module.descriptor().id(), UIPermission.REGISTER_RENDER_PASS);
            assertFalse(w.isOpen()); assertSame(parent, f.screen.getFocused()); assertEquals(1, closed[0]);
            f.prepare();
            assertFalse(f.dock.input(f.screen, new NativeInput.Character('b', 0))); assertEquals(1, inputs[0]);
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
