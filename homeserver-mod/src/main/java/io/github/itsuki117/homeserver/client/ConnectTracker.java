package io.github.itsuki117.homeserver.client;

/**
 * 最後に「接続」を押した先（ホストとポート）を覚えておく。
 * {@code ConnectScreen.startConnecting} の入口（Mixin）で記録し、接続失敗の画面で取り出す。
 */
public final class ConnectTracker {
    public record Target(String host, int port, long at) {}

    private static volatile Target last;

    private ConnectTracker() {}

    public static void remember(String host, int port) {
        last = new Target(host, port, System.currentTimeMillis());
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
