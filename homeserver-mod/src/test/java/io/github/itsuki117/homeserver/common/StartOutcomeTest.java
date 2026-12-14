package io.github.itsuki117.homeserver.common;

import org.junit.jupiter.api.Test;

import static io.github.itsuki117.homeserver.common.StartOutcome.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class StartOutcomeTest {
    static String body(String state, boolean deviceOnline, String lastError) {
        return "{\"accepted\":false,\"reason\":null,\"state\":\"" + state + "\",\"deviceOnline\":" + deviceOnline
                + ",\"lastError\":" + (lastError == null ? "null" : "\"" + lastError + "\"") + ",\"players\":[]}";
    }

    @Test
    void acceptedWithDeviceOnlineIsStarting() {
        assertEquals(STARTING, StartOutcome.from(202, body("requested", true, null)).kind());
    }

    @Test
    void alreadyInProgress() {
        assertEquals(STARTING, StartOutcome.from(409, body("waking", true, null)).kind());
        assertEquals(STARTING, StartOutcome.from(409, body("starting", false, null)).kind()); // 電源はもう入っている
        assertEquals(RUNNING, StartOutcome.from(409, body("running", true, null)).kind());
        assertEquals(STOPPING, StartOutcome.from(409, body("stopping", true, null)).kind());
    }

    @Test
    void deviceOfflineWhileWaitingForPower() {
        assertEquals(DEVICE_OFFLINE, StartOutcome.from(202, body("requested", false, null)).kind());
        assertEquals(DEVICE_OFFLINE, StartOutcome.from(409, body("waking", false, null)).kind());
    }

    @Test
    void lastErrorIsPassedThrough() {
        StartOutcome o = StartOutcome.from(409, body("waking", true, "wake_timeout"));
        assertEquals("wake_timeout", o.lastError());
        assertNull(StartOutcome.from(202, body("requested", true, null)).lastError());
    }

    @Test
    void errors() {
        assertEquals(UNAUTHORIZED, StartOutcome.from(401, "{\"error\":\"unauthorized\"}").kind());
        assertEquals(API_ERROR, StartOutcome.from(500, "oops").kind());
        assertEquals(500, StartOutcome.from(500, "oops").httpStatus());
        assertEquals(API_ERROR, StartOutcome.from(202, "not json").kind());
        assertEquals(API_ERROR, StartOutcome.from(202, "{}").kind());
        assertEquals(API_ERROR, StartOutcome.from(409, body("weird", true, null)).kind());
        assertEquals(API_ERROR, StartOutcome.unreachable().kind());
        assertEquals(0, StartOutcome.unreachable().httpStatus());
    }
}
