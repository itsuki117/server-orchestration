package io.github.itsuki117.homeserver.client;

import net.minecraft.client.multiplayer.ServerData;

/**
 * 最後に「接続」を押した先を覚えておく。
 * {@code ConnectScreen.startConnecting} の入口（Mixin）で記録し、接続失敗の画面で取り出す。
 */
public final class ConnectTracker {
    /** data は一覧の項目（直接接続などでは null のこともある） */
    public record Target(String host, int port, ServerData data, long at) {
        public String address() {
            if (data != null && data.ip != null && !data.ip.isBlank()) return data.ip;
            return host.contains(":") ? "[" + host + "]:" + port : host + ":" + port;
        }

        public String name() {
            return data != null && data.name != null ? data.name : address();
        }
    }

    private static volatile Target last;

    private ConnectTracker() {}

    public static void remember(String host, int port, ServerData data) {
        last = new Target(host, port, data, System.currentTimeMillis());
    }

    /** 取り出して消す。古すぎるもの（maxAgeMs より前）は捨てる */
    public static Target take(long maxAgeMs) {
        Target t = last;
        last = null;
        if (t == null || System.currentTimeMillis() - t.at() > maxAgeMs) return null;
        return t;
    }

    public static void clear() {
        last = null;
    }
}
