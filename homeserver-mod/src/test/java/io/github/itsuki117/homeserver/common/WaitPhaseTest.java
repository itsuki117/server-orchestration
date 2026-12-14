package io.github.itsuki117.homeserver.common;

import org.junit.jupiter.api.Test;

import static io.github.itsuki117.homeserver.common.WaitPhase.*;
import static org.junit.jupiter.api.Assertions.*;

class WaitPhaseTest {
    static ApiStatus s(String state, boolean device, String err) {
        return new ApiStatus(state, device, err);
    }

    @Test
    void followsTheApiStates() {
        assertEquals(REQUESTING, decide(null, false));
        assertEquals(REQUESTED, decide(s("requested", true, null), false));
        assertEquals(WAKING, decide(s("waking", true, null), false));
        assertEquals(STARTING, decide(s("starting", true, null), false));
        assertEquals(ALMOST, decide(s("running", true, null), false)); // ポートは開いたが、まだ ping が通らない
        assertEquals(STOPPING, decide(s("stopping", true, null), false));
        assertEquals(REQUESTING, decide(s("stopped", true, null), false));
        assertEquals(FAILED, decide(s("stopped", true, "start_timeout"), false));
    }

    @Test
    void pingDecidesReadiness() {
        assertEquals(READY, decide(null, true)); // API に届かなくても、ping が通れば参加できる
        assertEquals(READY, decide(s("starting", true, null), true));
        assertEquals(READY, decide(s("stopped", true, "wake_timeout"), true));
    }

    @Test
    void requestsAgainOnlyAfterACleanStop() {
        assertTrue(shouldRequestStart(s("stopped", true, null)));
        assertFalse(shouldRequestStart(s("stopped", true, "wake_timeout")));
        assertFalse(shouldRequestStart(s("stopping", true, null)));
        assertFalse(shouldRequestStart(null));
    }

    @Test
    void deviceOfflineMattersOnlyBeforePowerOn() {
        assertTrue(deviceOffline(s("requested", false, null)));
        assertTrue(deviceOffline(s("waking", false, null)));
        assertFalse(deviceOffline(s("starting", false, null)));
        assertFalse(deviceOffline(s("running", false, null)));
        assertFalse(deviceOffline(s("requested", true, null)));
        assertFalse(deviceOffline(null));
    }
}
