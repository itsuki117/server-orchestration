package io.github.itsuki117.homeserver.server;

import io.github.itsuki117.homeserver.common.ApiClient;
import io.github.itsuki117.homeserver.common.ReportJson;
import org.slf4j.Logger;

import java.util.Collection;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * 状態報告を専用の 1 本のスレッドで順に送る。サーバースレッドは待たせない。
 * API が落ちていても例外は外に出さず、ログを間引いて出す。
 */
public final class StatusReporter {
    private final ApiClient api; // null なら報告しない
    private final Logger log;
    private final ExecutorService exec;
    private int consecutiveFailures; // exec のスレッドからだけ触る

    public StatusReporter(ApiClient api, Logger log) {
        this.api = api;
        this.log = log;
        this.exec = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "homeserver-report");
            t.setDaemon(true);
            return t;
        });
    }

    public boolean enabled() {
        return api != null;
    }

    public void report(String state, Collection<String> players, Integer maxPlayers) {
        if (api == null || exec.isShutdown()) return;
        String body = ReportJson.build(state, players, maxPlayers);
        exec.execute(() -> send(state, body));
    }

    private void send(String state, String body) {
        try {
            int code = api.postJson("/v1/server/report", body);
            if (code / 100 == 2) {
                if (consecutiveFailures > 0) {
                    log.info("[homeserver] API reachable again after {} failed report(s)", consecutiveFailures);
                }
                consecutiveFailures = 0;
            } else if (code == 401) {
                fail(state, "HTTP 401: serverToken does not match the API's SERVER_TOKEN");
            } else {
                fail(state, "HTTP " + code);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            fail(state, e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage()));
        }
    }

    private void fail(String state, String why) {
        consecutiveFailures++;
        if (consecutiveFailures == 1 || consecutiveFailures % 10 == 0) {
            log.warn("[homeserver] report '{}' failed ({} in a row): {}", state, consecutiveFailures, why);
        }
    }

    /** 残りの報告を最大 waitMs だけ待ってから止める（シャットダウンを遅らせないため） */
    public void close(long waitMs) {
        exec.shutdown();
        try {
            if (!exec.awaitTermination(waitMs, TimeUnit.MILLISECONDS)) {
                exec.shutdownNow();
                log.warn("[homeserver] gave up waiting for the final status report");
            }
        } catch (InterruptedException e) {
            exec.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
