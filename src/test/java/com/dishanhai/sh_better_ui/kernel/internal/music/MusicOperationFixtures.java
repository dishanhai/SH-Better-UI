// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.internal.music;

import com.dishanhai.sh_better_ui.kernel.api.music.OnlineMusicPlayer;
import com.dishanhai.sh_better_ui.kernel.api.music.OnlineMusicSource;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongConsumer;

public final class MusicOperationFixtures {
    private MusicOperationFixtures() {}

    public static OnlineMusicPlayer searchSession(OnlineMusicSource source) {
        return new OnlinePlayerSession(List.of(source),
                () -> { throw new AssertionError("A revoked result must not start playback"); },
                uri -> { throw new AssertionError("A revoked result must not fetch audio"); });
    }


    /** Real session/queue/transport with deliberately inaudible deterministic playback. */
    public static OnlineMusicPlayer offlinePlayback(OnlineMusicSource source, AtomicLong time,
                                                     LongConsumer started) {
        return new OnlinePlayerSession(List.of(source), () -> new PlaybackOutput() {
            private OnlineMusicPlayer.State state = OnlineMusicPlayer.State.IDLE;

            @Override public void start(byte[] bytes, long position, boolean playing) {
                time.set(position);
                state = playing ? OnlineMusicPlayer.State.PLAYING : OnlineMusicPlayer.State.PAUSED;
                started.accept(position);
            }
            @Override public void pause() { state = OnlineMusicPlayer.State.PAUSED; }
            @Override public void resume() { state = OnlineMusicPlayer.State.PLAYING; }
            @Override public OnlineMusicPlayer.State state() { return state; }
            @Override public long positionMs() { return time.get(); }
            @Override public void close() { state = OnlineMusicPlayer.State.CLOSED; }
        }, uri -> {
            if (!"playback-fixture.invalid".equals(uri.getHost())) throw new AssertionError("Unexpected stream request");
            return new byte[]{1};
        });
    }
    public static SessionMusicOperations registry(OnlineMusicPlayer player) {
        return new SessionMusicOperations(player);
    }
}
