package io.github.itsuki117.homeserver.common;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** Cloud Run API への HTTP（同期）。呼び出し側が専用スレッドから使う。 */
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
        HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(timeout)
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
        return http.send(req, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    static String stripTrailingSlash(String s) {
        String r = s;
        while (r.endsWith("/")) r = r.substring(0, r.length() - 1);
        return r;
    }
}
