package io.github.itsuki117.homeserver.common;

import java.util.Collection;
import java.util.Locale;

/**
 * サーバー一覧の接続先（ホストとポート）が、設定した自宅サーバーのアドレスのどれかと同じかを調べる。
 * 書き方は {@code host}、{@code host:port}、{@code [IPv6]:port}。ポートを省くと 25565。
 * ホスト名の大文字小文字と末尾のドットは区別しない。
 */
public final class AddressMatcher {
    public static final int DEFAULT_PORT = 25565;

    public record HostPort(String host, int port) {}

    private AddressMatcher() {}

    public static boolean matches(String host, int port, Collection<? extends String> configured) {
        if (host == null || configured == null) return false;
        HostPort target = new HostPort(normalizeHost(host), port);
        for (String c : configured) {
            HostPort hp = parse(c);
            if (hp != null && hp.equals(target)) return true;
        }
        return false;
    }

    /** 解釈できなければ null */
    public static HostPort parse(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (t.isEmpty()) return null;
        String host;
        int port = DEFAULT_PORT;
        if (t.startsWith("[")) {
            int end = t.indexOf(']');
            if (end < 0) return null;
            host = t.substring(1, end);
            String rest = t.substring(end + 1);
            if (!rest.isEmpty()) {
                if (!rest.startsWith(":")) return null;
                Integer p = parsePort(rest.substring(1));
                if (p == null) return null;
                port = p;
            }
        } else {
            int first = t.indexOf(':');
            if (first >= 0 && first == t.lastIndexOf(':')) {
                host = t.substring(0, first);
                Integer p = parsePort(t.substring(first + 1));
                if (p == null) return null;
                port = p;
            } else {
                host = t; // コロンなし、または括弧なしの IPv6
            }
        }
        host = normalizeHost(host);
        return host.isEmpty() ? null : new HostPort(host, port);
    }

    static String normalizeHost(String h) {
        String r = h.trim().toLowerCase(Locale.ROOT);
        while (r.endsWith(".")) r = r.substring(0, r.length() - 1);
        return r;
    }

    private static Integer parsePort(String s) {
        try {
            int p = Integer.parseInt(s.trim());
            return p >= 1 && p <= 65535 ? p : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
