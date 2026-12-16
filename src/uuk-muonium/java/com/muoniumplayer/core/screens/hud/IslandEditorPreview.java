// Author: dishanhai
package com.muoniumplayer.core.screens.hud;

import com.dishanhai.sh_better_ui.client.gui.scaled.MusicTypography;
import com.dishanhai.sh_better_ui.client.gui.scaled.UiPreferences;
import com.muoniumplayer.compat.lwjgl2.Keyboard;
import com.muoniumplayer.compat.mc.Gui;
import com.muoniumplayer.core.rendering.DownloadDynamicIsland;
import com.muoniumplayer.core.rendering.font.CFontRenderer;
import com.muoniumplayer.core.rendering.rendersystem.RenderSystem;
import com.muoniumplayer.core.settings.HudConfig;
import com.muoniumplayer.render.skija.SkijaShapes;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** 两个编辑器共用同一实绘胶囊及移动提示，不在游戏或聊天画面注册鼠标监听。 */
final class IslandEditorPreview {
    private IslandEditorPreview() {}

    /** 在预览之前绘制，参考线不会盖住读数、松手提示和完成按钮。 */
    static void drawAlignment(HudOverlayStage stage, int width, int height, int color) {
        if (!stage.movingIsland()) return;
        if (Math.abs(HudConfig.dynamicIslandX - .5) * width < HudOverlayStage.SNAP_THRESHOLD) {
            Gui.drawRect(width / 2, 0, width / 2 + 1, height, color);
        }
        if (Math.abs(HudConfig.dynamicIslandY) < HudOverlayStage.SNAP_THRESHOLD) {
            int y = (int) DownloadDynamicIsland.defaultTop();
            Gui.drawRect(0, y, width, y + 1, color);
        }
    }

    static void draw(HudOverlayStage stage, CFontRenderer font, int mouseX, int mouseY,
                     boolean editable, boolean controlsAbove) {
        double[] r = DownloadDynamicIsland.renderEditorIsland();
        stage.presentIsland(editable ? r : null, DownloadDynamicIsland.defaultTop());
        if (!editable || r == null) return;

        boolean dragging = stage.isEngaged(HudOverlayStage.Kind.ISLAND);
        boolean hover = !controlsAbove && stage.overIsland(mouseX, mouseY);
        boolean focus = !controlsAbove && stage.islandFocused();
        boolean active = dragging || hover || focus;
        boolean contrast = UiPreferences.configured().highContrast();
        // 轮廓贴着真实外形，外暗内亮，在浅色天空和暗色洞穴上都能看清。
        SkijaShapes.roundedOutline(r[0] - 2, r[1] - 2, r[2] + 4, r[3] + 4, r[4] + 2,
                contrast ? 4 : active ? 3 : 2, contrast ? 0xFF000000 : active ? 0xD0141424 : 0x70141424);
        SkijaShapes.roundedOutline(r[0] - 2, r[1] - 2, r[2] + 4, r[3] + 4, r[4] + 2,
                dragging || contrast ? 2 : 1, contrast ? 0xFFFFFFFF : dragging ? 0xFFD6C6FF : active ? 0xFFFFFFFF : 0xAAFFFFFF);
        double cx = r[0] + r[2] * .5;
        double bottom = r[1] + r[3];
        // 给底部「完成」和提示各留一行，避免尚未触发按钮让位时提示先被遮住。
        boolean below = bottom + 70 <= RenderSystem.getLayoutHeight() || r[1] < 26;
        if (!active) {
            // 提手画在胶囊命中区内，不能出现“看得到把手却按不住”的假热区。
            SkijaShapes.roundedRect(cx - 8, bottom - 2, 16, 2, 1, 0xFFE9EDFF);
            return;
        }
        String text = HudCenterSections.text(dragging ? "island_drop" : focus ? "island_keys" : "island_drag");
        if (focus && stage.canUndoIsland()) text += HudCenterSections.text("island_undo");
        text = font.trim(text, Math.max(1, RenderSystem.getLayoutWidth() - 20));
        double labelWidth = font.getStringWidthD(text) + 16;
        double x = Math.max(2, Math.min(RenderSystem.getLayoutWidth() - labelWidth - 2, cx - labelWidth * .5));
        double y = below ? bottom + 6 : Math.max(2, r[1] - 25);
        SkijaShapes.roundedRect(x, y, labelWidth, 19, 9, contrast ? 0xFF000000 : 0xEE161826);
        font.drawString(text, x + 8, y + (19 - font.getFontHeight()) * .5, 0xFFF4F5FF);
    }

    static boolean key(HudOverlayStage stage, int key) {
        if (key == Keyboard.KEY_TAB) {
            boolean handled = stage.toggleIslandFocus();
            if (handled && stage.islandFocused()) announce();
            return handled;
        }
        if (!stage.islandFocused() || stage.isEngaged(HudOverlayStage.Kind.ISLAND)) return false;
        if (key == Keyboard.KEY_Z && (Keyboard.isKeyDown(Keyboard.KEY_LCONTROL)
                || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL)) && stage.undoIsland()) {
            HudConfig.save();
            announce();
            return true;
        }
        int dx = key == Keyboard.KEY_LEFT ? -1 : key == Keyboard.KEY_RIGHT ? 1 : 0;
        int dy = key == Keyboard.KEY_UP ? -1 : key == Keyboard.KEY_DOWN ? 1 : 0;
        if (dx == 0 && dy == 0 && key != Keyboard.KEY_HOME) return false;
        if (stage.nudgeIsland(dx, dy, (int) RenderSystem.getLayoutWidth(), (int) RenderSystem.getLayoutHeight())) {
            HudConfig.save();
            announce();
        }
        return true;
    }

    private static void announce() {
        if (Minecraft.getInstance().getNarrator() == null) return;
        String position = HudCenterSections.text("island_position", Math.round(HudConfig.dynamicIslandX * 100) + "%",
                Math.max(0, Math.round(DownloadDynamicIsland.defaultTop() + HudConfig.dynamicIslandY)));
        MusicTypography.narrate(Component.literal(position + " " + HudCenterSections.text("island_keys")));
    }
}
