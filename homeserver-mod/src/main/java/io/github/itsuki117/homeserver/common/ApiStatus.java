package io.github.itsuki117.homeserver.common;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** {@code GET /v1/status} と {@code POST /v1/start} の応答のうち、画面で使う部分（Minecraft に依存しない）。 */
public record ApiStatus(String state, boolean deviceOnline, String lastError) {

    /** 読めなければ null */
    public static ApiStatus parse(String body) {
        try {
            JsonElement e = JsonParser.parseString(body == null ? "" : body);
            if (!e.isJsonObject()) return null;
            JsonObject o = e.getAsJsonObject();
            String state = str(o, "state");
            if (state == null) return null;
            JsonElement d = o.get("deviceOnline");
            boolean online = d != null && d.isJsonPrimitive() && d.getAsBoolean();
            return new ApiStatus(state, online, str(o, "lastError"));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }
}
