package io.github.itsuki117.homeserver.common;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ApiClientTest {
    HttpServer stub;
    final AtomicReference<String> auth = new AtomicReference<>();
    final AtomicReference<String> path = new AtomicReference<>();
    final AtomicReference<String> body = new AtomicReference<>();
    final AtomicReference<String> contentType = new AtomicReference<>();
    volatile int status = 200;

    @BeforeEach
    void start() throws Exception {
        stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        stub.createContext("/", ex -> {
            auth.set(ex.getRequestHeaders().getFirst("Authorization"));
            contentType.set(ex.getRequestHeaders().getFirst("Content-Type"));
            path.set(ex.getRequestMethod() + " " + ex.getRequestURI().getPath());
            body.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] out = "{\"state\":\"running\"}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        stub.start();
    }

    @AfterEach
    void stop() {
        stub.stop(0);
    }

    String base() {
        return "http://127.0.0.1:" + stub.getAddress().getPort();
    }

    @Test
    void postsJsonWithBearerToken() throws Exception {
        ApiClient c = new ApiClient(base() + "/", "  test-token ", Duration.ofSeconds(2));
        int code = c.postJson("/v1/server/report", "{\"state\":\"running\"}");
        assertEquals(200, code);
        assertEquals("POST /v1/server/report", path.get());
        assertEquals("Bearer test-token", auth.get());
        assertEquals("application/json", contentType.get());
        assertEquals("{\"state\":\"running\"}", body.get());
    }

    @Test
    void returnsErrorStatusInsteadOfThrowing() throws Exception {
        status = 401;
        assertEquals(401, new ApiClient(base(), "wrong", Duration.ofSeconds(2)).postJson("/v1/server/report", "{}"));
    }

    @Test
    void connectionFailureThrows() {
        int port = stub.getAddress().getPort();
        stub.stop(0);
        ApiClient c = new ApiClient("http://127.0.0.1:" + port, "t", Duration.ofSeconds(2));
        assertThrows(ConnectException.class, () -> c.postJson("/v1/server/report", "{}"));
    }

    @Test
    void stripsTrailingSlashes() {
        assertEquals("https://x.run.app", ApiClient.stripTrailingSlash("https://x.run.app//"));
    }

    @Test
    void asyncPostReturnsStatusAndBody() throws Exception {
        status = 409;
        ApiClient.Response r = new ApiClient(base(), "secret", Duration.ofSeconds(2))
                .postJsonAsync("/v1/start", "{\"player\":\"Steve\"}")
                .get(5, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(409, r.status());
        assertEquals("{\"state\":\"running\"}", r.body());
        assertEquals("POST /v1/start", path.get());
        assertEquals("Bearer secret", auth.get());
        assertEquals("{\"player\":\"Steve\"}", body.get());
    }

    @Test
    void asyncConnectionFailureCompletesExceptionally() {
        int port = stub.getAddress().getPort();
        stub.stop(0);
        var f = new ApiClient("http://127.0.0.1:" + port, "t", Duration.ofSeconds(2)).postJsonAsync("/v1/start", "{}");
        assertThrows(java.util.concurrent.ExecutionException.class, () -> f.get(5, java.util.concurrent.TimeUnit.SECONDS));
    }

    @Test
    void asyncGetSendsTokenWithoutBody() throws Exception {
        ApiClient.Response r = new ApiClient(base(), "secret", Duration.ofSeconds(2))
                .getAsync("/v1/status")
                .get(5, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(200, r.status());
        assertEquals("GET /v1/status", path.get());
        assertEquals("Bearer secret", auth.get());
        assertEquals("", body.get());
    }
}
