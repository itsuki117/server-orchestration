package io.github.itsuki117.homeserver.server;

import com.sun.net.httpserver.HttpServer;
import io.github.itsuki117.homeserver.common.ApiClient;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

class StatusReporterTest {
    @Test
    void sendsReportsInOrderAndFlushesOnClose() throws Exception {
        List<String> got = new CopyOnWriteArrayList<>();
        HttpServer stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        stub.createContext("/v1/server/report", ex -> {
            got.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            ex.sendResponseHeaders(200, -1);
            ex.close();
        });
        stub.start();
        try {
            ApiClient api = new ApiClient("http://127.0.0.1:" + stub.getAddress().getPort(), "t", Duration.ofSeconds(2));
            StatusReporter r = new StatusReporter(api, LoggerFactory.getLogger("test"));
            r.report("starting", List.of(), 10);
            r.report("running", List.of("Steve"), 10);
            r.report("stopping", List.of("Steve"), 10);
            r.report("stopped", List.of(), null);
            r.close(3_000);
            assertEquals(4, got.size());
            assertTrue(got.get(0).contains("\"starting\""));
            assertTrue(got.get(1).contains("\"Steve\""));
            assertTrue(got.get(3).contains("\"stopped\""));
            r.report("running", List.of(), 10); // 閉じた後は何もしない（例外も出さない）
        } finally {
            stub.stop(0);
        }
    }

    @Test
    void apiDownDoesNotThrowAndCloseIsBounded() {
        StatusReporter r = new StatusReporter(new ApiClient("http://127.0.0.1:1", "t", Duration.ofSeconds(1)), LoggerFactory.getLogger("test"));
        r.report("running", List.of(), 10);
        long t0 = System.currentTimeMillis();
        r.close(3_000);
        assertTrue(System.currentTimeMillis() - t0 < 3_500);
    }

    @Test
    void disabledReporterIsANoop() {
        StatusReporter r = new StatusReporter(null, LoggerFactory.getLogger("test"));
        assertFalse(r.enabled());
        r.report("running", List.of(), 10);
        r.close(100);
    }
}
