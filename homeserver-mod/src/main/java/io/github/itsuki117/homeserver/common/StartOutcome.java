package io.github.itsuki117.homeserver.common;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * {@code POST /v1/start} の結果を、画面に出す案内の種類に直す（Minecraft に依存しない）。
 */
public record StartOutcome(Kind kind, String lastError, int httpStatus) {
    public enum Kind {
        /** 起動を受け付けた、またはすでに起動の途中 */
        STARTING,
        /** API 上はもう動いている（MC だけ落ちているなど） */
        RUNNING,
        /** 停止の途中 */
        STOPPING,
        /** 起動装置（ESP32）がオフラインで、起動できない */
        DEVICE_OFFLINE,
        /** 合言葉が違う */
        UNAUTHORIZED,
        /** API に届かない・想定外の応答 */
        API_ERROR
    }

    public static StartOutcome unreachable() {
        return new StartOutcome(Kind.API_ERROR, null, 0);
    }

    public static StartOutcome from(int status, String body) {
        if (status == 401) return new StartOutcome(Kind.UNAUTHORIZED, null, status);
        if (status != 202 && status != 409) return new StartOutcome(Kind.API_ERROR, null, status);

        JsonObject o;
        try {
            JsonElement e = JsonParser.parseString(body == null ? "" : body);
            if (!e.isJsonObject()) return new StartOutcome(Kind.API_ERROR, null, status);
            o = e.getAsJsonObject();
        } catch (RuntimeException e) {
            return new StartOutcome(Kind.API_ERROR, null, status);
        }
        String state = str(o, "state");
        boolean deviceOnline = o.has("deviceOnline") && o.get("deviceOnline").isJsonPrimitive()
                && o.get("deviceOnline").getAsBoolean();
        String lastError = str(o, "lastError");

        Kind kind;
        if (state == null) {
            kind = Kind.API_ERROR;
        } else {
            kind = switch (state) {
                case "running" -> Kind.RUNNING;
                case "stopping" -> Kind.STOPPING;
                case "starting" -> Kind.STARTING; // もう電源は入っている
                // 起動を待っている状態で ESP32 が見えないなら、電源は入らない
                case "stopped", "requested", "waking" -> deviceOnline ? Kind.STARTING : Kind.DEVICE_OFFLINE;
                default -> Kind.API_ERROR;
            };
        }
        return new StartOutcome(kind, lastError, status);
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }
}
