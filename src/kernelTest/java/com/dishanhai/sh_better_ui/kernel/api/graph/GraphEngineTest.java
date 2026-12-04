// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.graph;

import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.stream.IntStream;

import static com.dishanhai.sh_better_ui.kernel.api.graph.GraphGeometry.*;
import static org.junit.jupiter.api.Assertions.*;

final class GraphEngineTest {
    private static GraphTopology.Link link(int from, int to) { return new GraphTopology.Link(from, to); }
    private static GraphRouting.Edge edge(int width) {
        return new GraphRouting.Edge(GraphRouting.Port.automatic(), GraphRouting.Port.automatic(),
                GraphRouting.Style.ROUNDED, width, 15);
    }

    @Test void cyclicComponentsAndSharedChildrenStayNavigable() {
        var graph = new GraphTopology(7, List.of(link(0, 1), link(0, 2), link(1, 3), link(2, 3),
                link(3, 1), link(4, 5), link(5, 4), link(6, 6)));
        assertEquals(List.of(0, 4, 6), graph.roots());
        assertEquals(List.of(0, 1, 3), graph.entryPath(3));
        var folded = new BitSet();
        folded.set(1);
        assertTrue(graph.visible(folded).get(3));
        folded.set(2);
        assertFalse(graph.visible(folded).get(3));
        var trace = graph.trace(3);
        assertEquals(2, trace.cycle().cardinality());
        assertTrue(trace.upstream().get(0));
        assertFalse(trace.downstream().get(0));
        for (int i = 0; i < graph.links().size(); i++) {
            var link = graph.links().get(i);
            if (!graph.feedback(i)) assertTrue(graph.rank(link.to()) > graph.rank(link.from()));
        }
    }

    @Test void layoutsMeasureTextAndPreserveRetainedCoordinates() {
        var graph = new GraphTopology(7, List.of(link(0, 1), link(0, 2), link(1, 3), link(1, 5), link(2, 4), link(2, 6)));
        var nodes = IntStream.range(0, 7).mapToObj(i ->
                new GraphLayout.Node(90 + 18 * i, 33 + 7 * i, i < 4 ? "source" : "output", null)).toList();
        for (var mode : GraphLayout.Mode.values()) {
            var layout = GraphLayout.arrange(graph, nodes, mode, Map.of(0, new Point(-100, -100)));
            assertEquals(new Point(-100, -100), layout.nodes().get(0).center());
            for (int i = 0; i < nodes.size(); i++) {
                var box = layout.nodes().get(i);
                assertEquals(nodes.get(i).width(), box.width(), .000001);
                assertEquals(nodes.get(i).height(), box.height(), .000001);
                for (int j = i + 1; j < nodes.size(); j++) assertFalse(box.intersects(layout.nodes().get(j)), mode.toString());
            }
            checkRoutes(graph, layout, GraphRouting.route(graph, layout,
                    Collections.nCopies(graph.links().size(), edge(72)), mode));
        }
    }

    @Test void explicitPortsAvoidObstaclesAndLabelsDoNotCollide() {
        var graph = new GraphTopology(3, List.of(link(0, 2), link(0, 2), link(2, 0), link(1, 1)));
        var nodes = List.of(new GraphLayout.Node(100, 55, "", new Point(-200, 0)),
                new GraphLayout.Node(150, 98, "", new Point(0, 0)),
                new GraphLayout.Node(100, 55, "", new Point(200, 0)));
        var layout = GraphLayout.arrange(graph, nodes, GraphLayout.Mode.MANUAL);
        var a = new GraphRouting.Port(GraphRouting.Side.RIGHT, .2);
        var b = new GraphRouting.Port(GraphRouting.Side.LEFT, .8);
        var options = List.of(new GraphRouting.Edge(a, b, GraphRouting.Style.STRAIGHT, 70, 20),
                edge(100), edge(83), edge(54));
        var routing = GraphRouting.route(graph, layout, options, GraphLayout.Mode.MANUAL);
        var path = routing.routes().get(0).points();
        assertEquals(new Point(-150, -16.5), path.get(0));
        assertEquals(new Point(150, 16.5), path.get(path.size() - 1));
        assertNotEquals(path, routing.routes().get(1).points());
        checkRoutes(graph, layout, routing);
    }

    @Test void cameraKeepsWorldPositionUnderPointerAndDetailHasHysteresis() {
        var camera = new GraphCamera(.025, 4);
        camera.place(30, -30, 1);
        var anchor = camera.world(130, 70);
        camera.zoom(130, 70, 3, false);
        for (int i = 0; i < 40; i++) {
            camera.update(.016, false);
            assertEquals(anchor.x(), camera.world(130, 70).x(), .000001);
            assertEquals(anchor.y(), camera.world(130, 70).y(), .000001);
        }
        camera.zoom(130, 70, .01, true);
        assertEquals(.025, camera.pose().scale());
        var mode = GraphCamera.detail(GraphCamera.Detail.OVERVIEW, .64, 27);
        assertEquals(GraphCamera.Detail.TITLE, mode);
        assertEquals(mode, GraphCamera.detail(mode, .59, 25));
        assertEquals(GraphCamera.Detail.OVERVIEW, GraphCamera.detail(mode, .51, 22));
    }

    @Test void viewportReversalIsContinuousAndBidirectionalLinksTraceBothWays() {
        var a = new Box(5, 50, 450, 380);
        var b = new Box(24, 50, 220, 380);
        var viewport = new GraphMotion.Viewport(180);
        viewport.target(a, 0, true);
        viewport.target(b, 10, false);
        var middle = viewport.sample(100);
        viewport.target(a, 100, false);
        assertEquals(middle, viewport.sample(100));
        assertEquals(a, viewport.sample(280));
        var graph = new GraphTopology(2, List.of(new GraphTopology.Link(0, 1, true)));
        assertTrue(graph.trace(1).downstream().get(0));
        assertEquals(2, graph.trace(1).cycle().cardinality());
    }

    @Test void fitContinuesAtLowFrameRates() {
        var camera = new GraphCamera(.001, 4);
        camera.place(25, 25, .78);
        var area = new Box(0, -12000, 5300, 12000);
        var viewport = new Box(15, 46, 624, 336);
        camera.fit(area, viewport, .001, 1.3, false);
        for (int frame = 0; frame < 4; frame++) camera.update(.18, false);
        var visible = camera.world(viewport);
        assertTrue(visible.contains(area.left(), area.top()));
        assertTrue(visible.contains(area.right(), area.bottom()));
    }

    @Test void parallelDemoAndManualDecisionUseAuthoredLinks() {
        var graph = new GraphTopology(6, List.of(link(0, 1), link(0, 2), link(1, 3), link(2, 3), link(3, 4), link(3, 5)));
        var playback = new GraphPlayback(graph, List.of(GraphPlayback.Mode.PARALLEL, GraphPlayback.Mode.SEQUENCE,
                GraphPlayback.Mode.SEQUENCE, GraphPlayback.Mode.MERGE, GraphPlayback.Mode.SEQUENCE, GraphPlayback.Mode.SEQUENCE));
        assertTrue(playback.step());
        assertTrue(playback.step());
        assertTrue(playback.active(1) && playback.active(2));
        assertTrue(playback.step());
        assertFalse(playback.active(3));
        assertTrue(playback.step());
        assertTrue(playback.active(3));
        assertFalse(playback.step());
        assertEquals(List.of(4, 5), playback.choices());
        assertTrue(playback.choose(5));
        assertTrue(playback.active(5));
        assertFalse(playback.traversed(4));
        playback.reset();
        assertFalse(playback.traversed(5));
    }

    @Test void graphScaleSweep() {
        for (int count : new int[] {10, 50, 100, 500, 1000}) {
            var links = new ArrayList<GraphTopology.Link>();
            for (int i = 1; i < count; i++) {
                links.add(link((i - 1) / 2, i));
                if (i > 6 && i % 23 == 0) links.add(link(i, i / 3));
                if (i % 31 == 0) links.add(link(i - 2, i));
            }
            var sizes = IntStream.range(0, count).mapToObj(i -> new GraphLayout.Node(88 + (i * 19 % 123), 53 + i * 11 % 53)).toList();
            var options = IntStream.range(0, links.size()).mapToObj(i -> edge(i % 6 == 0 ? 44 + i % 39 : 0)).toList();
            long start = System.nanoTime();
            var graph = new GraphTopology(count, links);
            var layout = GraphLayout.arrange(graph, sizes, GraphLayout.Mode.LAYERED);
            long arranged = System.nanoTime();
            var routing = GraphRouting.route(graph, layout, options, GraphLayout.Mode.LAYERED);
            long routed = System.nanoTime();
            var seen = new BitSet();
            var center = layout.nodes().get(count / 2).center();
            Box viewport = Box.around(center, 1024, 560);
            for (int sample = 0; sample < 1000; sample++) layout.index().visit(viewport, seen::set);
            long indexed = System.nanoTime();
            System.out.printf(Locale.ROOT, "nodes=%d edges=%d layout=%.2fms routing=%.2fms query/1000=%.2fms visible=%d%n",
                    count, links.size(), (arranged - start) / 1e6, (routed - arranged) / 1e6, (indexed - routed) / 1e6,
                    seen.cardinality());
            assertTrue(seen.get(count / 2));
            assertEquals(count, graph.visible(new BitSet()).cardinality());
            checkRoutes(graph, layout, routing);
        }
    }

    private static void checkRoutes(GraphTopology graph, GraphLayout.Result layout, GraphRouting.Result routing) {
        var labels = new ArrayList<Box>();
        for (int i = 0; i < graph.links().size(); i++) {
            var edge = graph.links().get(i);
            var route = routing.routes().get(i);
            var points = route.points();
            assertTrue(points.size() >= 2);
            assertOnBoundary(layout.nodes().get(edge.from()), points.get(0));
            assertOnBoundary(layout.nodes().get(edge.to()), points.get(points.size() - 1));
            for (int p = 1; p < points.size(); p++) {
                Point a = points.get(p - 1), b = points.get(p);
                assertFalse(layout.index().any(Box.segment(a, b), id -> layout.nodes().get(id).inflate(-.01).touches(a, b)),
                        () -> "Edge " + edge + " crosses a node at " + a + " to " + b);
            }
            if (route.label() != null) {
                assertFalse(layout.index().any(route.label(), ignored -> true));
                assertTrue(labels.stream().noneMatch(route.label()::intersects));
                labels.add(route.label());
            }
        }
    }

    private static void assertOnBoundary(Box box, Point point) {
        assertTrue(box.contains(point.x(), point.y()));
        assertTrue(point.x() == box.left() || point.x() == box.right()
                || point.y() == box.top() || point.y() == box.bottom());
    }
}
