// Author: dishanhai
package com.dishanhai.sh_better_ui.client.lyrics;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class LyricPollSessionTest {
    @Test void sourceTracksConnectionIdentityAndOptOut() {
        var calls = new StringBuilder();
        var source = new LyricPollSession(() -> calls.append('+'), () -> calls.append('-'));
        var a = new Object(); var b = new Object();
        source.update(null); source.update(a); source.update(a);
        assertEquals("+", calls.toString());
        source.update(b); assertFalse(source.disconnect(a));
        assertTrue(source.active()); assertEquals("+-+", calls.toString());
        source.update(null); source.update(null); assertTrue(source.disconnect(b));
        assertFalse(source.active()); assertEquals("+-+-", calls.toString());
    }

    @Test void shutdownDoesNotWaitForAnotherTick() {
        var calls = new StringBuilder();
        var source = new LyricPollSession(() -> calls.append('+'), () -> calls.append('-'));
        source.update(new Object()); assertTrue(source.disconnect(null)); assertTrue(source.disconnect(null));
        assertEquals("+-", calls.toString()); assertFalse(source.active());
    }
}
