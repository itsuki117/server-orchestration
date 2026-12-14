package io.github.itsuki117.homeserver.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ApiStatusTest {
    @Test
    void parsesStatusBody() {
        ApiStatus s = ApiStatus.parse("{\"state\":\"waking\",\"deviceOnline\":true,\"lastError\":null,\"players\":[]}");
        assertEquals(new ApiStatus("waking", true, null), s);
    }

    @Test
    void parsesStartResponseWithLastError() {
        ApiStatus s = ApiStatus.parse("{\"accepted\":false,\"reason\":\"already_stopped\",\"state\":\"stopped\",\"deviceOnline\":false,\"lastError\":\"wake_timeout\"}");
        assertEquals(new ApiStatus("stopped", false, "wake_timeout"), s);
    }

    @Test
    void rejectsJunk() {
        assertNull(ApiStatus.parse("not json"));
        assertNull(ApiStatus.parse("{}"));
        assertNull(ApiStatus.parse("[]"));
        assertNull(ApiStatus.parse(null));
    }
}
