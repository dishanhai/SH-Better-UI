// Author: dishanhai
package com.muoniumplayer.core.rendering.svg;

import com.muoniumplayer.render.skija.SkijaNatives;
import io.github.humbleui.skija.Pixmap;
import io.github.humbleui.skija.Surface;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SmilSvgResourceTest {
    @Test
    void radialGradientUsesAnEllipticalObjectBoundingBox() {
        assertTrue(SkijaNatives.ensureLoaded());
        var compiled = SmilSvg.compile("""
                <svg viewBox="0 0 100 60">
                  <rect x="10" y="10" width="80" height="40" fill="url(#radial)"/>
                  <defs><radialGradient id="radial">
                    <stop offset="0" stop-color="red"/><stop offset="100%" stop-color="blue"/>
                  </radialGradient></defs>
                </svg>
                """);
        try (var scene = compiled.scene(); var surface = Surface.makeRasterN32Premul(100, 60);
             var pixels = new Pixmap()) {
            assertTrue(compiled.diagnostics().isEmpty());
            assertTrue(scene.drawViewport(surface.getCanvas(), 0, 0, 0, 100, 60));
            assertTrue(surface.peekPixels(pixels));
            assertTrue((pixels.getColor(50, 30) >> 16 & 0xff) > 240);
            int horizontal = pixels.getColor(20, 30) & 0xff;
            int vertical = pixels.getColor(50, 15) & 0xff;
            assertTrue(Math.abs(horizontal - vertical) < 8);
            assertTrue(horizontal > 160 && horizontal < 215);
            assertTrue((pixels.getColor(89, 30) & 0xff) > 240);
        }
    }

    @Test
    void radialUserSpacePercentagesUseTheViewportAndNormalizedDiagonal() {
        assertTrue(SkijaNatives.ensureLoaded());
        var compiled = SmilSvg.compile("""
                <svg viewBox="0 0 100 50">
                  <rect x="10" y="10" width="80" height="35" fill="url(#radial)"/>
                  <defs>
                    <radialGradient id="radial" gradientUnits="userSpaceOnUse" cx="25%" cy="50%" r="20%">
                      <stop offset="0" stop-color="red"/><stop offset="1" stop-color="blue"/>
                    </radialGradient>
                  </defs>
                </svg>
                """);
        try (var scene = compiled.scene(); var surface = Surface.makeRasterN32Premul(100, 50);
             var pixels = new Pixmap()) {
            assertTrue(compiled.diagnostics().isEmpty());
            assertTrue(scene.drawViewport(surface.getCanvas(), 0, 0, 0, 100, 50));
            assertTrue(surface.peekPixels(pixels));
            assertTrue((pixels.getColor(25, 25) >> 16 & 0xff) > 240);
            int transition = pixels.getColor(36, 25) & 0xff;
            assertTrue(transition > 165 && transition < 210);
            assertEquals(0xff0000ff, pixels.getColor(41, 25));
        }
    }

    @Test
    void radialUnsupportedFeaturesProduceDiagnosticsAndZeroRadiusUsesTheLastStop() {
        assertTrue(SkijaNatives.ensureLoaded());
        var compiled = SmilSvg.compile("""
                <svg viewBox="0 0 30 30">
                  <rect width="30" height="30" fill="url(#radial)"/>
                  <defs>
                    <radialGradient id="radial" r="0" fx="10%" spreadMethod="reflect" gradientTransform="scale(2)">
                      <stop offset="0" stop-color="red"/><stop offset="1" stop-color="blue" stop-opacity=".5"/>
                      <animate attributeName="opacity" from="0" to="1" dur="1s"/>
                    </radialGradient>
                  </defs>
                </svg>
                """);
        try (var scene = compiled.scene(); var surface = Surface.makeRasterN32Premul(30, 30);
             var pixels = new Pixmap()) {
            assertEquals(Set.of("Unsupported SVG radial gradient attribute: fx",
                    "Unsupported SVG radial gradient spread method: reflect",
                    "Unsupported SVG radial gradient attribute: gradientTransform",
                    "Unsupported SVG gradient animation: opacity"), Set.copyOf(compiled.diagnostics()));
            assertFalse(scene.animated());
            assertTrue(scene.drawViewport(surface.getCanvas(), 0, 0, 0, 30, 30));
            assertTrue(surface.peekPixels(pixels));
            assertEquals(0x7f0000ff, pixels.getColor(15, 15));
        }
    }

    @Test
    void resolvesLaterDefinitionsForDrawingAndPicking() {
        assertTrue(SkijaNatives.ensureLoaded());
        var compiled = SmilSvg.compile("""
                <svg viewBox="0 0 80 50">
                  <rect id="part" width="80" height="50" clip-path="url(#limit)" fill="url(#ink)"/>
                  <g><defs>
                    <clipPath id="limit"><rect width="40" height="50"/></clipPath>
                    <linearGradient id="ink">
                      <stop offset="0" stop-color="#f8c66c"/><stop offset="1" stop-color="#f8c66c"/>
                    </linearGradient>
                  </defs></g>
                </svg>
                """);
        try (var scene = compiled.scene(); var surface = Surface.makeRasterN32Premul(80, 50);
             var pixels = new Pixmap()) {
            surface.getCanvas().clear(0);
            assertTrue(scene.drawViewport(surface.getCanvas(), 0, 0, 0, 80, 50));
            assertTrue(surface.peekPixels(pixels));
            assertEquals(0xfff8c66c, pixels.getColor(10, 25));
            assertEquals(0, pixels.getColor(55, 25));
            assertEquals("part", scene.hit(0, 80, 50, 10, 25, Set.of("part")));
            assertNull(scene.hit(0, 80, 50, 55, 25, Set.of("part")));
        }
    }

    @Test
    void usesInheritedFillAndStrokeOpacityInPixelsAndPicking() {
        assertTrue(SkijaNatives.ensureLoaded());
        var compiled = SmilSvg.compile("""
                <svg viewBox="0 0 100 50">
                  <g fill-opacity="0" stroke-opacity="50%" fill="red" stroke="blue">
                    <rect id="stroke" x="10" y="10" width="30" height="30" stroke-width="8"/>
                    <rect id="fill" x="60" y="10" width="30" height="30" stroke-width="8"
                          fill-opacity=".5" stroke-opacity="0"/>
                  </g>
                </svg>
                """);
        try (var scene = compiled.scene(); var surface = Surface.makeRasterN32Premul(100, 50);
             var pixels = new Pixmap()) {
            var targets = Set.of("fill", "stroke");
            surface.getCanvas().clear(0);
            assertTrue(scene.drawViewport(surface.getCanvas(), 0, 0, 0, 100, 50));
            assertTrue(surface.peekPixels(pixels));
            assertEquals(0, pixels.getColor(20, 25));
            assertEquals(0x7f0000ff, pixels.getColor(9, 25));
            assertEquals(0x7fff0000, pixels.getColor(70, 25));
            assertEquals(0, pixels.getColor(57, 25));
            assertNull(scene.hit(0, 100, 50, 20, 25, targets));
            assertEquals("stroke", scene.hit(0, 100, 50, 9, 25, targets));
            assertEquals("fill", scene.hit(0, 100, 50, 70, 25, targets));
            assertNull(scene.hit(0, 100, 50, 57, 25, targets));
        }
    }

    @Test
    void samplesFiniteFractionalRepeatsAndHandlesTheEndBoundary() {
        assertTrue(SkijaNatives.ensureLoaded());
        var compiled = SmilSvg.compile("""
                <svg viewBox="0 0 100 50">
                  <rect id="freeze" width="6" height="6">
                    <animateTransform attributeName="transform" type="translate" from="0 0" to="40 0"
                                      dur="2s" repeatCount="2.25" fill="freeze"/>
                  </rect>
                  <rect id="remove" y="10" width="6" height="6">
                    <animateTransform attributeName="transform" type="translate" from="0 0" to="40 0"
                                      dur="2s" repeatCount="2.25"/>
                  </rect>
                  <rect id="integer" y="20" width="6" height="6">
                    <animateTransform attributeName="transform" type="translate" from="0 0" to="40 0"
                                      dur="2s" repeatCount="2" fill="freeze"/>
                  </rect>
                  <rect id="discrete" y="30" width="6" height="6" display="none">
                    <animate attributeName="display" values="none;inline" calcMode="discrete"
                             dur="2s" repeatCount="2" fill="freeze"/>
                  </rect>
                </svg>
                """);
        try (var scene = compiled.scene()) {
            var targets = Set.of("freeze", "remove", "integer", "discrete");
            assertEquals(4.5, scene.duration());
            assertEquals("freeze", scene.hit(2.75, 100, 50, 17, 2, targets));
            assertEquals("freeze", scene.hit(4.5, 100, 50, 12, 2, targets));
            assertEquals("freeze", scene.hit(8, 100, 50, 12, 2, targets));
            assertEquals("remove", scene.hit(4.5, 100, 50, 2, 12, targets));
            assertNull(scene.hit(4.5, 100, 50, 12, 12, targets));
            assertEquals("integer", scene.hit(4, 100, 50, 42, 22, targets));
            assertNull(scene.hit(.5, 100, 50, 2, 32, targets));
            assertEquals("discrete", scene.hit(1.25, 100, 50, 2, 32, targets));
            assertEquals("discrete", scene.hit(4, 100, 50, 2, 32, targets));
        }
    }

    @Test
    void animatedGeometryAndClipShareTheViewportHitTransform() {
        assertTrue(SkijaNatives.ensureLoaded());
        var compiled = SmilSvg.compile("""
                <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
                  <defs><clipPath id="limit"><rect width="15" height="30"/></clipPath></defs>
                  <g id="part" clip-path="url(#limit)" uge:bind-opacity="machine.running">
                    <animateTransform attributeName="transform" type="translate" from="0 0" to="50 0" dur="2s" fill="freeze"/>
                    <rect width="20" height="20" fill="#f8c66c"/>
                  </g>
                </svg>
                """);
        try (var scene = compiled.scene()) {
            var targets = Set.of("part");
            assertTrue(compiled.diagnostics().isEmpty());
            assertTrue(scene.animated());
            assertEquals("part", scene.hit(0, 200, 100, 61, 10, targets));
            assertNull(scene.hit(0, 200, 100, 68, 10, targets));
            assertNull(scene.hit(0, 200, 100, 61, 10, targets, java.util.Map.of("machine.running", false)));
            assertNull(scene.hit(1, 200, 100, 61, 10, targets));
            assertEquals("part", scene.hit(1, 200, 100, 86, 10, targets));
            assertEquals("part", scene.hit(5, 200, 100, 105, 10, targets));
        }
    }

    @Test
    void rejectsActiveContentAndExternalReferences() {
        assertTrue(SkijaNatives.ensureLoaded());
        assertThrows(IllegalArgumentException.class, () -> SmilSvg.compile("<svg><script/></svg>"));
        assertThrows(IllegalArgumentException.class, () ->
                SmilSvg.compile("<svg><image href='https://example.invalid/image.png'/></svg>"));
        assertThrows(IllegalStateException.class, () ->
                SmilSvg.compile("<!DOCTYPE svg [<!ENTITY a SYSTEM 'file:///test'>]><svg/>"));
    }
}
