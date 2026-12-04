package com.dishanhai.sh_better_ui.client.font;

import com.dishanhai.sh_better_ui.ShBetterUi;
import com.muoniumplayer.core.management.FontManager;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.AbstractPackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.AddPackFindersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

@Mod.EventBusSubscriber(modid = ShBetterUi.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class LocalPingFangResources extends AbstractPackResources {
    private static final String ID = "shbui-system-pingfang";
    private static final String NAMESPACE = ShBetterUi.MOD_ID;
    private static final String FACE = "font/system_pingfang.otf";
    private static final String DEFINITION = "font/system_pingfang.json";
    private static final Set<String> ALIASES = Set.of("font/mp_ui.json", "font/mp_ui_semibold.json",
            "font/music_ui.json", "font/music_ui_semibold.json");
    private static final String REFERENCE = """
            {"providers":[{"type":"reference","id":"sh_better_ui:system_pingfang"}]}
            """;
    private static final String PROVIDERS = """
            {"providers":[{"type":"ttf","file":"sh_better_ui:system_pingfang.otf","size":11,"oversample":3,"shift":[0,0]},
            {"type":"reference","id":"minecraft:default"}]}
            """;

    private final Path path;
    LocalPingFangResources(Path path) { super(ID, true); this.path = path; }

    @SubscribeEvent public static void register(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.CLIENT_RESOURCES) return;
        Path path = FontManager.localPingFangFile();
        if (path == null) return;
        event.addRepositorySource(accept -> {
            Pack pack = Pack.readMetaAndCreate(ID, Component.literal("SHBUI: PingFang SC"), true,
                    ignored -> new LocalPingFangResources(path), PackType.CLIENT_RESOURCES,
                    Pack.Position.TOP, PackSource.BUILT_IN);
            if (pack != null) accept.accept(pack);
        });
    }

    @Override public IoSupplier<InputStream> getRootResource(String... parts) {
        if (parts.length != 1 || !parts[0].equals(PACK_META)) return null;
        return json("{\"pack\":{\"pack_format\":" + SharedConstants.RESOURCE_PACK_FORMAT
                + ",\"description\":\"Locally installed PingFang SC for SHBUI\"}}");
    }

    @Override public IoSupplier<InputStream> getResource(PackType type, ResourceLocation id) {
        if (type != PackType.CLIENT_RESOURCES || !NAMESPACE.equals(id.getNamespace())) return null;
        String key = id.getPath();
        if (FACE.equals(key)) return () -> Files.newInputStream(path);
        if (DEFINITION.equals(key)) return json(PROVIDERS);
        return ALIASES.contains(key) ? json(REFERENCE) : null;
    }

    @Override public void listResources(PackType type, String namespace, String prefix, ResourceOutput output) {
        if (type != PackType.CLIENT_RESOURCES || !NAMESPACE.equals(namespace)) return;
        emit(prefix, DEFINITION, output);
        for (String alias : ALIASES) emit(prefix, alias, output);
    }

    private void emit(String prefix, String key, ResourceOutput output) {
        if (prefix.isEmpty() || key.startsWith(prefix + "/")) {
            ResourceLocation id = new ResourceLocation(NAMESPACE, key);
            output.accept(id, getResource(PackType.CLIENT_RESOURCES, id));
        }
    }

    @Override public Set<String> getNamespaces(PackType type) {
        return type == PackType.CLIENT_RESOURCES ? Set.of(NAMESPACE) : Set.of();
    }

    private static IoSupplier<InputStream> json(String json) {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        return () -> new ByteArrayInputStream(bytes);
    }
    @Override public void close() {}
}
