package com.dishanhai.sh_better_ui.client.font;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import static org.junit.jupiter.api.Assertions.*;

class LocalPingFangResourcesTest {
    @TempDir Path directory;

    @Test void streamsOneSharedLocalFaceForAllShbuiFontIds() throws Exception {
        Path file = directory.resolve("PingFangSC-Regular.otf");
        byte[] sample = {1, 2, 3};
        Files.write(file, sample);
        try (var pack = new LocalPingFangResources(file)) {
            var type = PackType.CLIENT_RESOURCES;
            for (String font : new String[]{"mp_ui", "mp_ui_semibold", "music_ui", "music_ui_semibold"}) {
                try (var in = pack.getResource(type, new ResourceLocation("sh_better_ui", "font/" + font + ".json")).get()) {
                    assertTrue(new String(in.readAllBytes(), StandardCharsets.UTF_8).contains("sh_better_ui:system_pingfang"));
                }
            }
            var paths = new HashSet<ResourceLocation>();
            pack.listResources(type, "sh_better_ui", "font", (id, stream) -> paths.add(id));
            assertEquals(5, paths.size());
            var id = new ResourceLocation("sh_better_ui", "font/system_pingfang.otf");
            try (var in = pack.getResource(type, id).get()) { assertArrayEquals(sample, in.readAllBytes()); }
            assertNull(pack.getResource(PackType.SERVER_DATA, id));
            assertNull(pack.getResource(type, new ResourceLocation("minecraft", "font/default.json")));
        }
    }
}
