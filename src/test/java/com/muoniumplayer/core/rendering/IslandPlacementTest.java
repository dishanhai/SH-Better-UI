// Author: dishanhai
package com.muoniumplayer.core.rendering;

import com.muoniumplayer.core.settings.HudConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IslandPlacementTest {
    @Test
    void layoutAndNotificationGrowthKeepTheirAnchorUntilTheyWouldLeaveTheWindow() {
        float originalX = HudConfig.dynamicIslandX, originalY = HudConfig.dynamicIslandY;
        try {
            HudConfig.dynamicIslandX = .75f;
            HudConfig.dynamicIslandY = 110f;
            for (double viewport : new double[] { 320, 640, 960 }) {
                for (double scale : new double[] { .6, .88, 1.35 }) {
                    double width = 100 * scale;
                    assertEquals(viewport * .75, DynamicIslandLayoutCalculator.centerX(viewport, width), .0001);
                    assertEquals(116, DynamicIslandLayoutCalculator.top(190, 24 * scale, 6), .0001);
                    assertEquals(117, DynamicIslandLayoutCalculator.top(190, 24 * scale, 7), .0001);
                }
            }
            HudConfig.dynamicIslandX = .95f;
            HudConfig.dynamicIslandY = 509f;
            assertEquals(225, DynamicIslandLayoutCalculator.centerX(320, 190), .0001);
            assertEquals(190, DynamicIslandLayoutCalculator.top(220, 30, 6), .0001);
            assertEquals(515, DynamicIslandLayoutCalculator.top(700, 30, 6), .0001);
            assertEquals(.95f, HudConfig.dynamicIslandX);
            assertEquals(509f, HudConfig.dynamicIslandY);
            assertEquals(50, DynamicIslandLayoutCalculator.centerX(100, 190), .0001);
            assertEquals(0, DynamicIslandLayoutCalculator.top(10, 30, 7), .0001);
        } finally {
            HudConfig.dynamicIslandX = originalX;
            HudConfig.dynamicIslandY = originalY;
        }
    }

    @Test
    void draggingNearAnEdgeKeepsMusicButtonsAndSeekAtTheirDrawnLocations() {
        for (double cx : new double[] { 85, 555 }) {
            var f = MusicCardMotion.frame(1, cx, 320, 160, 26, 46, 14, .88).fit(0, 0, 640, 360);
            double[] bounds = { f.x(), f.y(), f.width(), f.height(), f.radius() };
            for (var target : MusicCardLayout.Target.values()) {
                double x = MusicCardLayout.controlX(target);
                if (!Double.isFinite(x)) continue;
                double[] p = MusicCardLayout.designPoint(f.contentX() + x * f.contentScale(),
                        f.contentY() + MusicCardLayout.CONTROLS_Y * f.contentScale(), bounds);
                assertEquals(target, MusicCardLayout.hit(p[0], p[1], true, true));
            }
            double seek = MusicCardLayout.PROGRESS_X + .75 * MusicCardLayout.PROGRESS_WIDTH;
            double[] p = MusicCardLayout.designPoint(f.contentX() + seek * f.contentScale(),
                    f.contentY() + MusicCardLayout.PROGRESS_Y * f.contentScale(), bounds);
            assertEquals(MusicCardLayout.Target.SEEK, MusicCardLayout.hit(p[0], p[1], true, true));
            assertEquals(.75, MusicCardLayout.seekFraction(p[0]), .0001);
            assertEquals(MusicCardLayout.Target.NONE, MusicCardLayout.hit(0, 0, true, true));
        }
    }

    @Test
    void expandedCardAndSeekControlsMoveInsideViewportWithoutDisplacingAnchor() {
        for (double openness : new double[] { .02, .12, .35, .8, 1 }) {
            for (double center : new double[] { 80, 400, 720 }) {
                var raw = MusicCardMotion.frame(openness, center, 412, 160, 26, 46, 14, 1);
                var fitted = raw.fit(0, 0, 800, 450);
                assertEquals(raw.anchorX(), fitted.anchorX());
                assertEquals(raw.anchorY(), fitted.anchorY());
                assertEquals(raw.width(), fitted.width());
                assertEquals(raw.height(), fitted.height());
                assertEquals(raw.contentX() - raw.x(), fitted.contentX() - fitted.x(), .0001);
                assertEquals(raw.contentY() - raw.y(), fitted.contentY() - fitted.y(), .0001);
                assertTrue(fitted.x() >= -.0001 && fitted.x() + fitted.width() <= 800.0001);
                assertTrue(fitted.y() >= -.0001 && fitted.y() + fitted.height() <= 450.0001);
            }
        }
        var center = MusicCardMotion.frame(1, 400, 6, 160, 26, 46, 14, 1);
        assertSame(center, center.fit(0, 0, 800, 450));
    }
}
