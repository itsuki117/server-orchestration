package io.github.itsuki117.homeserver.common;

import java.util.Set;

/**
 * 起動待ちの画面に出す段階（Minecraft に依存しない）。
 * 「参加できる」かどうかは API ではなく、実際にサーバーへ ping が通ったかで決める。
 * API の running は 25565 が開いた時点で立つが、Forge はワールドを読み込む前にポートを開くため。
 */
public enum WaitPhase {
    /** 起動を依頼している（まだ API の応答がない） */
    REQUESTING,
    /** 依頼済み。ESP32 が WoL を送るのを待っている */
    REQUESTED,
    /** 電源を入れている */
    WAKING,
    /** OS は起動し、MC がワールドを読み込んでいる */
    STARTING,
    /** API 上は動いているが、まだ ping が通らない */
    ALMOST,
    /** 前回の停止処理の途中。止まったら依頼し直す */
    STOPPING,
    /** ping が通った。参加できる */
    READY,
    /** 起動に失敗した（API の lastError） */
    FAILED;

    private static final Set<String> WAITING_FOR_POWER = Set.of("stopped", "requested", "waking");

    public static WaitPhase decide(ApiStatus s, boolean pingOk) {
        if (pingOk) return READY;
        if (s == null) return REQUESTING;
        return switch (s.state()) {
            case "requested" -> REQUESTED;
            case "waking" -> WAKING;
            case "starting" -> STARTING;
            case "running" -> ALMOST;
            case "stopping" -> STOPPING;
            case "stopped" -> s.lastError() != null ? FAILED : REQUESTING;
            default -> REQUESTING;
        };
    }

    /** 停止が終わって stopped に戻ったら、もう一度起動を依頼する（失敗で止まった場合は依頼しない） */
    public static boolean shouldRequestStart(ApiStatus s) {
        return s != null && "stopped".equals(s.state()) && s.lastError() == null;
    }

    /** 電源を入れる段階なのに ESP32 が見えない */
    public static boolean deviceOffline(ApiStatus s) {
        return s != null && !s.deviceOnline() && WAITING_FOR_POWER.contains(s.state());
    }
}
