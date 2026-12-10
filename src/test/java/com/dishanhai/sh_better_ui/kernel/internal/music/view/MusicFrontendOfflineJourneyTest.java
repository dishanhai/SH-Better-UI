// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.internal.music.view;

import com.dishanhai.sh_better_ui.client.gui.display.GraphicDisplayLayout.Bounds;
import com.dishanhai.sh_better_ui.client.lyrics.core.lyric.LrcParser;
import com.dishanhai.sh_better_ui.client.lyrics.core.lyric.LyricTimeline;
import com.dishanhai.sh_better_ui.kernel.api.music.*;
import com.dishanhai.sh_better_ui.kernel.internal.music.MusicOperationFixtures;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

import static com.dishanhai.sh_better_ui.kernel.internal.music.view.MusicFrontendRoutes.Page.*;
import static org.junit.jupiter.api.Assertions.*;

final class MusicFrontendOfflineJourneyTest {
    private static final long DURATION = 18_000;
    private static final OnlineTrack A = song("QA0001"), B = song("QA0002"), C = song("QA0003");
    private static final List<OnlineTrack> COLLECTION = List.of(A, B, A, C);
    private static final LyricTimeline TIMED_LINES = LrcParser.parse("""
            [00:00.00]离线验收：进站
            [00:02.00]复唱：仪表确认
            [00:04.50]复唱：仪表确认
            [00:07.00]离线验收：核对队列
            """, "", DURATION);

    @Test void routesAndSearchPreserveTheSelectedDuplicateAndAudioClockUntilAnExplicitSeek() throws Exception {
        var clock = new AtomicLong();
        var starts = new CopyOnWriteArrayList<Long>();
        try (var player = MusicOperationFixtures.offlinePlayback(new Source(), clock, starts::add)) {
            var routes = new MusicFrontendRoutes();
            var library = new MusicFrontendLibrary(player);
            var search = new MusicFrontendSearch(player, routes);
            var transport = new MusicFrontendTransport(player);
            var motion = new MusicFrontendRouteMotion();
            var wide = new Bounds(0, 0, 720, 450);
            var compact = new Bounds(0, 0, 208, 240);
            var desktopControls = MusicFrontendLayout.compute(wide, MusicFrontendLayout.Route.DISCOVER, false).transportControls();
            var compactControls = MusicFrontendLayout.compute(compact, MusicFrontendLayout.Route.DISCOVER, false).transportControls();
            assertEquals(DISCOVER, routes.current().page());
            assertNotNull(NativePlaylistDiscovery.discoveryUrl("qq"));
            assertEquals(List.of("qq"), library.providers());

            routes.select(LIBRARY);
            routes.remember("fixture-list", 37);
            var detailRoute = new MusicFrontendRoutes.Route(PLAYLIST, "qq", "44");
            var key = MusicFrontendLibrary.Key.detail("qq", "44");
            routes.open(detailRoute);
            library.open(key);
            assertEquals(MusicFrontendLibrary.Status.SIGN_IN, library.view().status());

            // Synthetic account context on an in-process provider. No account, network or disk is used.
            player.credentials("qq", "qa_fixture=1");
            library.retry();
            await(() -> { library.poll(); return library.view().status() == MusicFrontendLibrary.Status.READY; });
            assertTrue(library.play(library.view(), 2), "select the second occurrence of A");
            await(() -> player.snapshot().state() == OnlineMusicPlayer.State.PLAYING
                    && player.snapshot().lyricsState() == OnlineMusicPlayer.LyricsState.READY);
            assertEquals(List.of(0L), starts);
            var committed = player.queue().snapshot();
            assertEquals(COLLECTION, committed.tracks());
            assertEquals(2, committed.index());
            assertEquals(OnlineMusicQueue.Mode.SEQUENTIAL, committed.mode());
            clock.set(4_750);
            var firstFrame = transport.frame();

            library.open(null);
            routes.select(SEARCH);
            routes.searchDraft("fixture search");
            search.submit();
            await(() -> { search.poll(); return search.tracks().equals(List.of(C, B)); });
            routes.select(DISCOVER);
            routes.select(LIBRARY);
            assertEquals(new MusicFrontendRoutes.Memory("fixture-list", 37), routes.memory());
            routes.select(SEARCH);
            assertEquals("fixture search", routes.searchDraft());
            assertEquals(List.of(C, B), search.tracks());

            // Standard browse pages keep one pinned transport geometry at any fixed window size.
            for (var page : MusicFrontendLayout.DESTINATIONS) {
                routes.select(MusicFrontendRoutes.Page.valueOf(page.name()));
                assertEquals(desktopControls, MusicFrontendLayout.compute(wide, page, true).transportControls());
                assertEquals(compactControls, MusicFrontendLayout.compute(compact, page, true).transportControls());
                var reduced = motion.sample(routes.current(), page.ordinal(), 1_000L + page.ordinal() * 40L, true);
                assertEquals(1f, reduced.progress());
                assertEquals(0, reduced.contentFade());
                assertEquals(0, reduced.headingOffset());
            }
            routes.open(MusicFrontendRoutes.Route.of(NOW_PLAYING));
            routes.open(MusicFrontendRoutes.Route.of(QUEUE));
            var queue = new MusicFrontendQueue(player);
            assertSame(committed.tracks(), queue.read().tracks());
            assertEquals(2, queue.read().activeIndex());
            assertTrue(routes.back());
            routes.open(MusicFrontendRoutes.Route.of(LYRICS));
            var beforeSeek = transport.presentation(true);
            assertEquals(firstFrame.occurrenceId(), beforeSeek.transport().occurrenceId());
            assertEquals(firstFrame.seekKey(), beforeSeek.transport().seekKey());
            assertEquals(4_750L, beforeSeek.lyrics().songPositionMs());
            assertEquals(List.of(0L), starts, "navigation draws and reads, never restarts the audio session");

            var lyrics = new MusicLyricsModel();
            var content = beforeSeek.lyrics().content();
            lyrics.content(content, OnlineLyricPresentation.lines(content.timeline()));
            lyrics.playback(beforeSeek.lyrics().songPositionMs(), beforeSeek.lyrics().seekable());
            assertEquals(2, lyrics.activeIndex(), "equal text at 2000/4500 must use playhead time, not text");
            lyrics.focus(1); // the browse-only path never issues a seek
            assertTrue(lyrics.browsing());
            assertEquals(2_000L, lyrics.seekTarget(1).orElseThrow());
            assertEquals(List.of(0L), starts);
            lyrics.follow();
            assertFalse(lyrics.browsing());
            assertTrue(transport.seekLyric(content, lyrics.seekTarget(3).orElseThrow()));
            assertEquals(List.of(0L, 7_000L), starts, "timed line applies exactly one seek");
            assertEquals(7_000L, transport.frame().displayedPositionMs());
            assertEquals(2, player.queue().snapshot().index(), "seek must not reset the list position");
            assertEquals(COLLECTION, player.queue().snapshot().tracks());

            assertEquals(MusicFrontendQueue.Result.APPLIED, queue.invoke(queue.row(queue.read(), 4, 0), MusicFrontendQueue.Action.PLAY));
            await(() -> player.snapshot().state() == OnlineMusicPlayer.State.PLAYING);
            assertEquals(0, player.queue().snapshot().index());
            assertFalse(transport.seekLyric(content, 4_500), "same song in another occurrence must reject the old lyric");
            assertEquals(List.of(0L, 7_000L, 0L), starts);
        }
    }

    private static OnlineTrack song(String id) {
        return new OnlineTrack("qq", id, id, id, "Offline fixture", "", DURATION);
    }

    private static final class Source implements OnlineMusicSource {
        @Override public String id() { return "qq"; }
        @Override public List<OnlineTrack> search(String query, int page, int limit) { return List.of(C, B); }
        @Override public boolean supportsPlaylistDetail() { return true; }
        @Override public OnlinePlaylistDetail playlistDetail(String playlistId) {
            return new OnlinePlaylistDetail(new OnlinePlaylist("qq", playlistId, "Offline fixture", COLLECTION.size()), COLLECTION);
        }
        @Override public void credentials(String ignored) {}
        @Override public Stream resolve(OnlineTrack track) {
            return new Stream(URI.create("https://playback-fixture.invalid/" + track.id()), 0, DURATION, false);
        }
        @Override public LyricTimeline lyrics(OnlineTrack track) { return TIMED_LINES; }
    }

    private static void await(BooleanSupplier completion) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (!completion.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(3);
        assertTrue(completion.getAsBoolean(), "offline fixture did not complete");
    }
}
