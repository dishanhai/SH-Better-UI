package com.muoniumplayer.core.screens.hud;

import com.muoniumplayer.core.settings.HudConfig;
import com.muoniumplayer.core.preset.domain.HudPresetDomain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Author: dishanhai
class HudOverlayStageTest {
    private static final int WIDTH = 800;
    private static final int HEIGHT = 450;
    private float savedX, savedY;

    @BeforeEach
    void setIslandOrigin() {
        savedX = HudConfig.dynamicIslandX;
        savedY = HudConfig.dynamicIslandY;
        HudConfig.dynamicIslandX = .5f;
        HudConfig.dynamicIslandY = 0f;
    }

    @AfterEach
    void restoreIsland() {
        HudConfig.dynamicIslandX = savedX;
        HudConfig.dynamicIslandY = savedY;
    }

    private static HudOverlayStage islandStage() {
        var stage = new HudOverlayStage();
        stage.presentIsland(new double[] { 320, 6, 160, 24, 12 }, 6);
        return stage;
    }

    @Test
    void islandMovesBeforeReleaseFromTheGrabOffsetAndSavesOnlyOnce() {
        var stage = islandStage();
        float infoX = HudConfig.infoX, lyricY = HudConfig.lyricY;
        stage.press(337, 14, WIDTH, HEIGHT, 48, 48);
        assertTrue(stage.isEngaged(HudOverlayStage.Kind.ISLAND));
        stage.drag(340, 16, WIDTH, HEIGHT);
        assertEquals(.5f, HudConfig.dynamicIslandX);
        stage.drag(397, 100, WIDTH, HEIGHT);
        assertEquals(460, HudConfig.dynamicIslandX * WIDTH, .001);
        assertEquals(86, HudConfig.dynamicIslandY);
        stage.presentIsland(new double[] { 380, 92, 160, 24, 12 }, 6);
        assertTrue(stage.overIsland(397, 100));
        assertFalse(stage.overIsland(337, 14));
        assertTrue(stage.release(477, 148, WIDTH, HEIGHT));
        assertEquals(540, HudConfig.dynamicIslandX * WIDTH, .001);
        assertEquals(134, HudConfig.dynamicIslandY);
        assertFalse(stage.release(499, 177, WIDTH, HEIGHT));
        assertFalse(stage.hasSelection());
        assertEquals(infoX, HudConfig.infoX);
        assertEquals(lyricY, HudConfig.lyricY);
    }

    @Test
    void crossingAlignmentGuidesNeverPullsTheIslandAwayFromTheCursor() {
        var stage = islandStage();
        stage.press(337, 14, WIDTH, HEIGHT, 48, 48);
        stage.drag(520, 92, WIDTH, HEIGHT);
        for (int delta = 10; delta >= -10; delta--) {
            stage.drag(337 + delta, 14 + delta, WIDTH, HEIGHT);
            assertTrue(stage.movingIsland());
            assertEquals(400 + delta, HudConfig.dynamicIslandX * WIDTH, .001);
            assertEquals(Math.max(-6, delta), HudConfig.dynamicIslandY);
            assertTrue(stage.guides.isEmpty(), "foreground guides must not cross the island");
        }
        assertTrue(stage.release(330, 20, WIDTH, HEIGHT));
        assertFalse(stage.movingIsland());
        assertEquals(393, HudConfig.dynamicIslandX * WIDTH, .001);
        assertEquals(6, HudConfig.dynamicIslandY);
    }

    @Test
    void islandUsesTheRoundedSurfaceNotItsCornersOrAnInvisibleProxy() {
        var stage = islandStage();
        assertFalse(stage.overIsland(320, 6));
        assertTrue(stage.overIsland(320, 18));
        assertFalse(stage.overIsland(400, 31));
        assertTrue(stage.overIsland(400, 29));
        assertFalse(stage.scroll(120, 400, 16, WIDTH, HEIGHT));
        stage.press(400, 18, WIDTH, HEIGHT, 48, 48);
        assertFalse(stage.release(400, 18, WIDTH, HEIGHT));
        assertTrue(stage.islandFocused());
        assertFalse(stage.hasSelection());
        stage.presentIsland(null, 0);
        assertFalse(stage.islandFocused());
        assertFalse(stage.overIsland(400, 18));
        assertFalse(stage.toggleIslandFocus());
    }

    @Test
    void noLeftoverCaptureAfterEscapeFocusLossOrPreviewDisappears() {
        var stage = islandStage();
        stage.press(400, 18, WIDTH, HEIGHT, 48, 48);
        stage.drag(-70, 850, WIDTH, HEIGHT);
        assertEquals(.1f, HudConfig.dynamicIslandX, .00001f);
        assertEquals(420, HudConfig.dynamicIslandY);
        assertTrue(stage.cancelGesture());
        assertFalse(stage.release(-70, 850, WIDTH, HEIGHT));
        assertEquals(.5f, HudConfig.dynamicIslandX);
        assertEquals(0, HudConfig.dynamicIslandY);
        stage.press(400, 18, WIDTH, HEIGHT, 48, 48);
        stage.drag(750, 231, WIDTH, HEIGHT);
        stage.presentIsland(null, 0);
        assertFalse(stage.release(750, 231, WIDTH, HEIGHT));
        assertEquals(.5f, HudConfig.dynamicIslandX);
        assertEquals(0, HudConfig.dynamicIslandY);
        assertTrue(stage.guides.isEmpty());
    }

    @Test
    void finalPointerSampleUsesCurrentShellSizeAndNeverDragsHiddenWidgets() {
        var stage = islandStage();
        stage.press(350, 18, WIDTH, HEIGHT, 48, 48);
        stage.presentIsland(new double[] { 280, 6, 240, 42, 21 }, 6);
        assertTrue(stage.release(999, -999, WIDTH, HEIGHT));
        assertEquals(680, HudConfig.dynamicIslandX * WIDTH, .001);
        assertEquals(-6, HudConfig.dynamicIslandY);
        assertFalse(stage.cancelGesture());
        stage.presentIsland(new double[] { 560, 0, 240, 42, 21 }, 6);
        stage.press(570, 18, WIDTH, HEIGHT, 48, 48);
        stage.drag(400, 200, WIDTH, HEIGHT);
        assertFalse(stage.release(570, 18, WIDTH, HEIGHT));
        assertEquals(680, HudConfig.dynamicIslandX * WIDTH, .001);
        assertEquals(-6, HudConfig.dynamicIslandY);
    }

    @Test
    void islandKeyboardFocusMovesExactlyOnePixelAndHomeDoesNotResetStyle() {
        var stage = islandStage();
        int style = HudConfig.dynamicIslandStyle;
        assertFalse(stage.nudgeIsland(1, 0, WIDTH, HEIGHT));
        assertTrue(stage.toggleIslandFocus());
        assertTrue(stage.nudgeIsland(1, 0, WIDTH, HEIGHT));
        assertTrue(stage.nudgeIsland(1, 0, WIDTH, HEIGHT));
        assertTrue(stage.nudgeIsland(0, -1, WIDTH, HEIGHT));
        assertEquals(402, HudConfig.dynamicIslandX * WIDTH, .001);
        assertEquals(-1, HudConfig.dynamicIslandY);
        assertTrue(stage.nudgeIsland(0, 0, WIDTH, HEIGHT));
        assertFalse(stage.nudgeIsland(0, 0, WIDTH, HEIGHT));
        assertEquals(.5f, HudConfig.dynamicIslandX);
        assertEquals(0, HudConfig.dynamicIslandY);
        assertEquals(style, HudConfig.dynamicIslandStyle);
    }

    @Test
    void missingReleaseRollsBackAndUndoOnlyRevertsTheLastDrop() {
        var stage = islandStage();
        stage.press(400, 16, WIDTH, HEIGHT, 48, 48);
        stage.updatePointer(true, 670, 180, WIDTH, HEIGHT);
        stage.updatePointer(false, 669, 180, WIDTH, HEIGHT);
        assertEquals(.5f, HudConfig.dynamicIslandX);
        assertEquals(0, HudConfig.dynamicIslandY);
        assertFalse(stage.canUndoIsland());
        stage.press(400, 16, WIDTH, HEIGHT, 48, 48);
        assertTrue(stage.release(610, 218, WIDTH, HEIGHT));
        assertTrue(stage.undoIsland());
        assertFalse(stage.undoIsland());
        assertEquals(.5f, HudConfig.dynamicIslandX);
        assertEquals(0, HudConfig.dynamicIslandY);
    }

    @Test
    void horizontalAnchorAppendsToPresetsAndOldVerticalOffsetStillRoundTrips() {
        var initial = HudConfig.toJson();
        try {
            var keys = new HudPresetDomain().shareKeys();
            assertEquals("dynamicIslandY", keys.get(157));
            assertEquals("islandMusicCapsuleMaxWidth", keys.get(170));
            assertEquals("dynamicIslandX", keys.get(171));
            var old = new com.google.gson.JsonObject();
            old.addProperty("dynamicIslandY", 85f);
            HudConfig.applyJson(old);
            assertEquals(.5f, HudConfig.dynamicIslandX);
            assertEquals(85f, HudConfig.dynamicIslandY);
            HudConfig.dynamicIslandX = .75f;
            HudConfig.dynamicIslandY = 510f;
            var saved = HudConfig.toJson();
            HudConfig.dynamicIslandX = .5f;
            HudConfig.dynamicIslandY = 0f;
            HudConfig.applyJson(saved);
            assertEquals(.75f, HudConfig.dynamicIslandX);
            assertEquals(510f, HudConfig.dynamicIslandY);
            HudConfig.applyJson(old);
            assertEquals(.75f, HudConfig.dynamicIslandX);
            old.addProperty("dynamicIslandX", "NaN");
            old.addProperty("dynamicIslandY", "Infinity");
            HudConfig.applyJson(old);
            assertEquals(.5f, HudConfig.dynamicIslandX);
            assertEquals(0f, HudConfig.dynamicIslandY);
        } finally {
            HudConfig.applyJson(initial);
        }
    }

    @Test
    void releasingAMovedCardRequestsOneSave() {
        float originalX = HudConfig.infoX;
        float originalY = HudConfig.infoY;
        float originalScale = HudConfig.infoScale;
        try {
            var stage = new HudOverlayStage();
            HudConfig.infoScale = 1f;
            HudConfig.infoX = 100f / (WIDTH - 230);
            HudConfig.infoY = 80f / (HEIGHT - 56);
            float startX = HudConfig.infoX;

            stage.press(160, 110, WIDTH, HEIGHT, 48, 48);
            stage.drag(200, 130, WIDTH, HEIGHT);
            assertNotEquals(startX, HudConfig.infoX);
            float previewX = HudConfig.infoX;
            assertTrue(stage.release(240, 130, WIDTH, HEIGHT));
            assertTrue(HudConfig.infoX > previewX);
            assertFalse(stage.release(240, 130, WIDTH, HEIGHT));
        } finally {
            HudConfig.infoX = originalX;
            HudConfig.infoY = originalY;
            HudConfig.infoScale = originalScale;
        }
    }

    @Test
    void titleClickBetweenFramesSelectsLyricsAndOuterHandleCanResize() {
        float originalX = HudConfig.lyricX;
        float originalY = HudConfig.lyricY;
        float originalW = HudConfig.lyricWidth;
        float originalH = HudConfig.lyricHeight;
        float originalScale = HudConfig.lyricScale;
        try {
            HudConfig.lyricScale = 1f;
            HudConfig.lyricWidth = 450f;
            HudConfig.lyricHeight = 140f;
            HudConfig.lyricX = 0.5f;
            HudConfig.lyricY = 0.5f;
            var stage = new HudOverlayStage();
            int[] lyrics = HudOverlayStage.widgetRect(HudOverlayStage.Kind.LYRICS, WIDTH, HEIGHT);
            int titleX = lyrics[0] + 30;
            int titleY = HudOverlayStage.labelY(lyrics);
            stage.press(titleX, titleY, WIDTH, HEIGHT, 48, 48);
            assertFalse(stage.release(titleX, titleY, WIDTH, HEIGHT));
            assertEquals(HudOverlayStage.Kind.LYRICS, stage.selected());

            int rightHandleX = lyrics[0] + lyrics[2] + 2;
            int rightHandleY = lyrics[1] + lyrics[3] / 2;
            stage.press(rightHandleX, rightHandleY, WIDTH, HEIGHT, 48, 48);
            stage.drag(rightHandleX + 30, rightHandleY, WIDTH, HEIGHT);
            assertEquals(480f, HudConfig.lyricWidth);
            assertEquals(140f, HudConfig.lyricHeight);
            assertEquals(lyrics[0], HudOverlayStage.widgetRect(HudOverlayStage.Kind.LYRICS, WIDTH, HEIGHT)[0]);

            assertTrue(stage.cancelGesture());
            assertEquals(450f, HudConfig.lyricWidth);
            assertEquals(0.5f, HudConfig.lyricX);
            assertFalse(stage.release(rightHandleX + 30, rightHandleY, WIDTH, HEIGHT));
        } finally {
            HudConfig.lyricX = originalX;
            HudConfig.lyricY = originalY;
            HudConfig.lyricWidth = originalW;
            HudConfig.lyricHeight = originalH;
            HudConfig.lyricScale = originalScale;
        }
    }
}
