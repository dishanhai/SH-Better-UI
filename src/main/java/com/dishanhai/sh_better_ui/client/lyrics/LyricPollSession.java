// Author: dishanhai
package com.dishanhai.sh_better_ui.client.lyrics;

/** The loopback lyric feed belongs to the current native network connection, not the JVM lifetime. */
final class LyricPollSession {
    private final Runnable start;
    private final Runnable stop;
    private Object owner;

    LyricPollSession(Runnable start, Runnable stop) { this.start = start; this.stop = stop; }
    boolean active() { return owner != null; }

    void update(Object next) {
        if (next == owner) return;
        if (owner != null) stop.run();
        owner = null;
        if (next != null) {
            start.run();
            owner = next;
        }
    }

    boolean disconnect(Object expected) {
        if (owner != null && expected != null && expected != owner) return false;
        update(null);
        return true;
    }
}
