package io.github.itsuki117.homeserver.common;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 自宅サーバーに本物の ping が通ったときの見た目（MOTD・バージョン・最大人数・ping 値・Forge の情報）を覚えておく。
 * サーバーが止まっているとき、サーバー一覧ではこれを出してオンラインに見せる。
 * ファイルは {@code config/homeserver-serverlist-cache.json}。秘密は含まない。
 */
public final class ServerListCache {
    public record Forge(String type, boolean compatible, int mods, String extraReason, boolean truncated) {}

    /** motdJson / versionJson は Minecraft の Component の JSON */
    public record Entry(String motdJson, String versionJson, int protocol, int maxPlayers, long ping, Forge forge) {}

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Path file;
    private final Map<String, Entry> entries = new LinkedHashMap<>();

    private ServerListCache(Path file) {
        this.file = file;
    }

    public static ServerListCache load(Path file) {
        ServerListCache c = new ServerListCache(file);
        try {
            if (Files.isRegularFile(file)) {
                Map<String, Entry> m = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        new TypeToken<Map<String, Entry>>() {}.getType());
                if (m != null) c.entries.putAll(m);
            }
        } catch (IOException | RuntimeException e) {
            // 壊れていたら空から始める（見た目だけの情報なので）
        }
        return c;
    }

    public static String key(AddressMatcher.HostPort hp) {
        return hp.host() + ":" + hp.port();
    }

    public Entry get(String key) {
        return entries.get(key);
    }

    /** 前と違うときだけ書き込む。書き込んだら true */
    public boolean remember(String key, Entry e) throws IOException {
        if (e.equals(entries.get(key))) return false;
        entries.put(key, e);
        Path parent = file.getParent();
        if (parent != null) Files.createDirectories(parent);
        Files.writeString(file, GSON.toJson(entries), StandardCharsets.UTF_8);
        return true;
    }
}
