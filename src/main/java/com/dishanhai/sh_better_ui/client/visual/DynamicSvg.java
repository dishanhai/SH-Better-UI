// Author: dishanhai
package com.dishanhai.sh_better_ui.client.visual;

import com.dishanhai.sh_better_ui.client.api.ShBetterUiApi;
import com.muoniumplayer.core.rendering.svg.SmilSvg;
import com.muoniumplayer.render.skija.SkijaGfx;
import com.muoniumplayer.render.skija.SkijaHost;
import com.muoniumplayer.render.skija.SkijaNatives;
import io.github.humbleui.types.Rect;
import net.minecraft.client.gui.GuiGraphics;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;

/** A compiled SVG/SVGZ shared by native UUK views. Its playback clock belongs to the view. */
public final class DynamicSvg implements AutoCloseable {
    private static final int MAX_BYTES = 1_048_576;
    private final SmilSvg.Compiled compiled;

    private DynamicSvg(SmilSvg.Compiled compiled) { this.compiled = compiled; }

    public static DynamicSvg compile(InputStream input, boolean compressed) throws IOException {
        try (var source = compressed ? new GZIPInputStream(input) : input) {
            var bytes = source.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw new IOException("SVG exceeds the decompressed byte budget");
            if (!SkijaNatives.ensureLoaded()) throw new IOException("Skija native library unavailable");
            return new DynamicSvg(SmilSvg.compile(new String(bytes, StandardCharsets.UTF_8)));
        }
    }

    public List<String> diagnostics() { return compiled.diagnostics(); }
    public boolean animated() { return compiled.scene().animated(); }
    public double duration() { return compiled.scene().duration(); }
    public double aspectRatio() { return compiled.scene().aspectRatio(); }

    public String hit(double time, double width, double height, double x, double y, Set<String> targets) {
        return compiled.scene().hit(time, width, height, x, y, targets);
    }

    public String hit(double time, double width, double height, double x, double y, Set<String> targets, Map<String, ?> values) {
        return compiled.scene().hit(time, width, height, x, y, targets, values);
    }

    /** Draw at native framebuffer resolution inside the caller's logical viewport. */
    public boolean draw(GuiGraphics graphics, double time, float x, float y, float width, float height,
                        int clipLeft, int clipTop, int clipRight, int clipBottom) {
        return draw(graphics, time, x, y, width, height, clipLeft, clipTop, clipRight, clipBottom, Map.of());
    }

    public boolean draw(GuiGraphics graphics, double time, float x, float y, float width, float height,
                        int clipLeft, int clipTop, int clipRight, int clipBottom, Map<String, ?> values) {
        if (width <= 0 || height <= 0 || clipLeft >= clipRight || clipTop >= clipBottom) return false;
        graphics.flush();
        boolean ownsFrame = !SkijaGfx.active();
        var canvas = ownsFrame ? SkijaHost.beginFrame() : SkijaGfx.canvas();
        if (canvas == null) return false;
        int save = canvas.getSaveCount();
        try {
            canvas.save();
            canvas.clipRect(Rect.makeLTRB(clipLeft, clipTop, clipRight, clipBottom));
            return compiled.scene().drawViewport(canvas, time, x, y, width, height, values);
        } finally {
            canvas.restoreToCount(save);
            if (ownsFrame) SkijaHost.endFrame();
        }
    }

    @Override public void close() { compiled.scene().close(); }

    /** Seconds on the UUK frame clock. Suspend leaves the current time intact. */
    public static final class Playback {
        private double time;
        private double rate = 1;
        private long seen = -1;
        private boolean playing = true;

        public double sample(boolean reducedMotion) {
            long now = ShBetterUiApi.motion().nowMs();
            if (playing && !reducedMotion && seen >= 0 && now - seen <= 250) {
                time = Math.max(0, time + Math.max(0, now - seen) * rate * .001);
            }
            seen = now;
            return time;
        }

        public boolean playing() { return playing; }
        public void setPlaying(boolean playing) { this.playing = playing; suspend(); }
        public void seek(double seconds) { if (Double.isFinite(seconds)) time = Math.max(0, seconds); suspend(); }
        public void setRate(double rate) { if (Double.isFinite(rate)) this.rate = Math.max(-8, Math.min(8, rate)); }
        public void suspend() { seen = -1; }
    }
}
