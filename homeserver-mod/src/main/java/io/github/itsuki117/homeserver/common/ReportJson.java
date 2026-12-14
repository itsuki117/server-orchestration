package io.github.itsuki117.homeserver.common;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** API に送る本文を作る（{@code POST /v1/server/report} と {@code POST /v1/start}）。 */
public final class ReportJson {
    public static final Set<String> STATES = Set.of("starting", "running", "stopping", "stopped");

    /** API 側と同じ制限（Minecraft のプレイヤー名）。合わない名前は送らない。API が 400 を返さないように */
    private static final Pattern PLAYER_RE = Pattern.compile("^[A-Za-z0-9_]{1,16}$");
    private static final int MAX_PLAYERS_IN_REPORT = 200;

    private ReportJson() {}

    public static String build(String state, Collection<String> players, Integer maxPlayers) {
        if (!STATES.contains(state)) throw new IllegalArgumentException("invalid state: " + state);
        JsonObject o = new JsonObject();
        o.addProperty("state", state);
        if (players != null) {
            JsonArray arr = new JsonArray();
            players.stream()
                    .filter(p -> p != null && PLAYER_RE.matcher(p).matches())
                    .limit(MAX_PLAYERS_IN_REPORT)
                    .forEach(arr::add);
            o.add("players", arr);
        }
        if (maxPlayers != null && maxPlayers >= 0 && maxPlayers <= 1000) {
            o.addProperty("maxPlayers", maxPlayers);
        }
        return o.toString();
    }

    /** {@code POST /v1/start} の本文。名前が API の制限に合わなければ省く */
    public static String startBody(String player) {
        JsonObject o = new JsonObject();
        if (player != null && PLAYER_RE.matcher(player).matches()) o.addProperty("player", player);
        return o.toString();
    }

    public static String build(String state, List<String> players) {
        return build(state, players, null);
    }
}
