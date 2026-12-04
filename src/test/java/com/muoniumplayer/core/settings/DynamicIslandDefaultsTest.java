// Author: gpt dot
package com.muoniumplayer.core.settings;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DynamicIslandDefaultsTest {
    @Test
    void freshAndResetSettingsKeepTheIslandOff() {
        JsonObject previous = HudConfig.toJson();
        try {
            assertFalse(HudConfig.defaultsJson().get("dynamicIslandEnabled").getAsBoolean());
            HudConfig.dynamicIslandEnabled = true;
            HudConfig.resetDynamicIslandAppearance();
            HudConfig.applyJson(new JsonObject());
            assertFalse(HudConfig.dynamicIslandEnabled);
        } finally {
            HudConfig.applyJson(previous);
        }
    }

    @Test
    void manuallyEnabledIslandStaysEnabledWhenSettingsAreReloaded() {
        JsonObject previous = HudConfig.toJson();
        try {
            HudConfig.dynamicIslandEnabled = true;
            JsonObject saved = HudConfig.toJson();
            HudConfig.resetDynamicIslandAppearance();
            HudConfig.applyJson(saved);
            assertTrue(HudConfig.dynamicIslandEnabled);
        } finally {
            HudConfig.applyJson(previous);
        }
    }
}
