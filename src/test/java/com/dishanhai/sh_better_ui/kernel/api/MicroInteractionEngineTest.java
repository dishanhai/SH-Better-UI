package com.dishanhai.sh_better_ui.kernel.api;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MicroInteractionEngineTest {
    private static final MicroInteractionEngine.Style IDLE = new MicroInteractionEngine.Style(0xff000000, 0, 0);
    private static final MicroInteractionEngine.Style HOVER = new MicroInteractionEngine.Style(0xffffffff, 0, 1);

    @Test
    void retargetsFromCurrentSampleWithoutQueuingPreviousStates() {
        try (var engine = new MicroInteractionEngine<String>()) {
            engine.beginFrame(0, false);
            var sample = engine.sample("button", IDLE, false, 120);
            assertSame(sample, engine.sample("button", HOVER, true, 120));
            engine.beginFrame(60, false);
            assertEquals(.5f, engine.sample("button", HOVER, true, 120).press(), .001f);
            assertEquals(.5f, engine.sample("button", IDLE, false, 120).emphasis(), .001f);
            engine.beginFrame(180, false);
            assertEquals(0, engine.sample("button", IDLE, false, 120).press());
            assertEquals(IDLE.fill(), sample.fill());
        }
    }

    @Test
    void snapsWithReducedMotionAndDisposesAbsentControls() {
        try (var engine = new MicroInteractionEngine<String>()) {
            engine.beginFrame(0, true);
            var sample = engine.sample("button", HOVER, true, 120);
            assertEquals(1, sample.press());
            engine.beginFrame(16, true);
            engine.endFrame();
            engine.beginFrame(32, true);
            engine.endFrame();
            assertNotSame(sample, engine.sample("button", IDLE, false, 120));
        }
    }
}
