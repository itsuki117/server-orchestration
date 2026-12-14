package io.github.itsuki117.homeserver.common;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/** Cloud Run API への HTTP。サーバー側は専用スレッドから同期で、クライアント側は非同期で使う。 */
public final class ApiClient {
    private final HttpClient http;
    private final String baseUrl;
    private final String token;
    private final Duration timeout;

    public ApiClient(String baseUrl, String token, Duration timeout) {
        this.baseUrl = stripTrailingSlash(baseUrl.trim());
        this.token = token.trim();
        this.timeout = timeout;
        this.http = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        URI.create(this.baseUrl + "/"); // 形式がおかしければここで例外
    }

    /** JSON を POST して HTTP ステータスを返す。通信エラーは例外。 */
    public int postJson(String path, String json) throws IOException, InterruptedException {
        return http.send(request(path, json), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    /** 応答のステータスと本文 */
    public record Response(int status, String body) {}

    /** JSON を非同期で POST する。通信エラーは失敗した future になる。 */
    public CompletableFuture<Response> postJsonAsync(String path, String json) {
        return http.sendAsync(request(path, json), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(r -> new Response(r.statusCode(), r.body()));
    }

    /** 非同期の GET */
    public CompletableFuture<Response> getAsync(String path) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(timeout)
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();
        return http.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(r -> new Response(r.statusCode(), r.body()));
    }

    private HttpRequest request(String path, String json) {
        return HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(timeout)
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
    }

    static String stripTrailingSlash(String s) {
        String r = s;
        while (r.endsWith("/")) r = r.substring(0, r.length() - 1);
        return r;
    }
}
