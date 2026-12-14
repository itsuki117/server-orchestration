package io.github.itsuki117.homeserver.common;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ReportJsonTest {
    @Test
    void buildsReportBody() {
        JsonObject o = JsonParser.parseString(ReportJson.build("running", List.of("Steve", "Alex_2"), 10)).getAsJsonObject();
        assertEquals("running", o.get("state").getAsString());
        assertEquals(2, o.getAsJsonArray("players").size());
        assertEquals("Alex_2", o.getAsJsonArray("players").get(1).getAsString());
        assertEquals(10, o.get("maxPlayers").getAsInt());
    }

    @Test
    void dropsNamesTheApiWouldReject() {
        JsonObject o = JsonParser.parseString(ReportJson.build("running", List.of("ok", "bad name", "x".repeat(17), ""), null)).getAsJsonObject();
        assertEquals(1, o.getAsJsonArray("players").size());
        assertFalse(o.has("maxPlayers"));
    }

    @Test
    void capsPlayerListAt200() {
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 250; i++) many.add("p" + i);
        JsonObject o = JsonParser.parseString(ReportJson.build("running", many, 300)).getAsJsonObject();
        assertEquals(200, o.getAsJsonArray("players").size());
    }

    @Test
    void omitsPlayersWhenNull() {
        JsonObject o = JsonParser.parseString(ReportJson.build("stopped", null, null)).getAsJsonObject();
        assertFalse(o.has("players"));
    }

    @Test
    void rejectsUnknownState() {
        assertThrows(IllegalArgumentException.class, () -> ReportJson.build("sleeping", List.of(), null));
    }

    @Test
    void startBodyIncludesOnlyValidNames() {
        assertEquals("{\"player\":\"Steve\"}", ReportJson.startBody("Steve"));
        assertEquals("{}", ReportJson.startBody("not valid"));
        assertEquals("{}", ReportJson.startBody(null));
    }
}
