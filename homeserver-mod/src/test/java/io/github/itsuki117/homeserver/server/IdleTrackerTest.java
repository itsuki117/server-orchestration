package io.github.itsuki117.homeserver.server;

import org.junit.jupiter.api.Test;

import static io.github.itsuki117.homeserver.server.IdleTracker.Action.*;
import static org.junit.jupiter.api.Assertions.*;

class IdleTrackerTest {
    static final long MIN = 60_000;
    static final long T0 = 1_000_000;

    IdleTracker tracker(long graceMin, long idleMin) {
        return new IdleTracker(T0, graceMin * MIN, idleMin * MIN, MIN);
    }

    @Test
    void nobodyEverJoins_stopsAfterIdleMinutesFromStart() {
        IdleTracker t = tracker(15, 90);
        assertEquals(NONE, t.update(T0 + 88 * MIN, 0));
        assertEquals(WARN, t.update(T0 + 89 * MIN, 0));
        assertEquals(NONE, t.update(T0 + 89 * MIN + 30_000, 0)); // 予告は 1 回だけ
        assertEquals(SHUTDOWN, t.update(T0 + 90 * MIN, 0));
        assertTrue(t.fired());
        assertEquals(NONE, t.update(T0 + 91 * MIN, 0)); // 停止は 1 回だけ
    }

    @Test
    void countsFromWhenTheLastPlayerLeft() {
        IdleTracker t = tracker(15, 90);
        assertEquals(NONE, t.update(T0 + 10 * MIN, 2));
        assertEquals(-1, t.shutdownAt());
        assertEquals(NONE, t.update(T0 + 100 * MIN, 0)); // ここから 0 人
        assertEquals(T0 + 190 * MIN, t.shutdownAt());
        assertEquals(NONE, t.update(T0 + 188 * MIN, 0));
        assertEquals(SHUTDOWN, t.update(T0 + 190 * MIN, 0));
    }

    @Test
    void playerJoiningAfterWarningCancels() {
        IdleTracker t = tracker(0, 90);
        assertEquals(WARN, t.update(T0 + 89 * MIN, 0));
        assertEquals(CANCEL, t.update(T0 + 89 * MIN + 10_000, 1));
        assertEquals(NONE, t.update(T0 + 90 * MIN, 1));
        assertEquals(NONE, t.update(T0 + 91 * MIN, 0)); // また 0 人から数え直し
        assertEquals(T0 + 181 * MIN, t.shutdownAt());
    }

    @Test
    void bootGraceDelaysShutdown() {
        IdleTracker t = tracker(30, 10);
        assertEquals(NONE, t.update(T0 + 10 * MIN, 0));
        assertEquals(T0 + 30 * MIN, t.shutdownAt());
        assertEquals(WARN, t.update(T0 + 29 * MIN, 0));
        assertEquals(SHUTDOWN, t.update(T0 + 30 * MIN, 0));
    }

    @Test
    void zeroMinutesDisables() {
        IdleTracker t = tracker(0, 0);
        assertFalse(t.enabled());
        assertEquals(NONE, t.update(T0 + 10_000 * MIN, 0));
        assertEquals(-1, t.shutdownAt());
    }
}
