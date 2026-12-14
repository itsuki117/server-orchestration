package io.github.itsuki117.homeserver.server;

/**
 * 無人時間の判定（Minecraft に依存しない純粋なロジック）。
 * <ul>
 *   <li>プレイヤー 0 人が {@code idleMs} 続いたら停止する。起動直後は 0 人から数え始める</li>
 *   <li>ただし起動から {@code bootGraceMs} は停止しない</li>
 *   <li>停止の {@code warnBeforeMs} 前に一度だけ予告する。その後に誰かが入れば取り消す</li>
 * </ul>
 */
public final class IdleTracker {
    public enum Action { NONE, WARN, CANCEL, SHUTDOWN }

    private final long startedAt;
    private final long bootGraceMs;
    private final long idleMs;
    private final long warnBeforeMs;

    private long emptySince;   // 0 人になった時刻。誰かいるときは -1
    private boolean warned;
    private boolean fired;

    public IdleTracker(long startedAt, long bootGraceMs, long idleMs, long warnBeforeMs) {
        this.startedAt = startedAt;
        this.bootGraceMs = Math.max(0, bootGraceMs);
        this.idleMs = idleMs;
        this.warnBeforeMs = Math.max(0, warnBeforeMs);
        this.emptySince = startedAt;
    }

    public boolean enabled() {
        return idleMs > 0;
    }

    public Action update(long now, int players) {
        if (fired || !enabled()) return Action.NONE;
        if (players > 0) {
            boolean wasWarned = warned;
            emptySince = -1;
            warned = false;
            return wasWarned ? Action.CANCEL : Action.NONE;
        }
        if (emptySince < 0) emptySince = now;
        long at = shutdownAt();
        if (now >= at) {
            fired = true;
            return Action.SHUTDOWN;
        }
        if (!warned && now >= at - warnBeforeMs) {
            warned = true;
            return Action.WARN;
        }
        return Action.NONE;
    }

    /** 今のまま誰も来なければ停止する時刻。誰かいる・無効のときは -1 */
    public long shutdownAt() {
        if (!enabled() || emptySince < 0) return -1;
        return Math.max(emptySince + idleMs, startedAt + bootGraceMs);
    }

    public boolean fired() {
        return fired;
    }
}
