package com.yeyamo.security.hardening.mail;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.function.Function;

/** Read the interface language only. Never forward the caller's headers or log the recipient. */
public final class RecipientLanguageClient implements Function<String, String> {
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(1)).followRedirects(HttpClient.Redirect.NEVER).build();
    private final String base;
    private final String token;

    public RecipientLanguageClient(String base, String token) {
        this.base = base.replaceFirst("/+$", "");
        this.token = token;
    }

    @Override public String apply(String id) {
        if (token == null || token.isBlank() || id == null || !id.matches("[a-zA-Z0-9_-]{1,120}")) return null;
        try {
            var request = HttpRequest.newBuilder(URI.create(base + "/internal/users/interface-language"))
                    .timeout(Duration.ofSeconds(2)).header("X-Internal-Token", token)
                    .header("X-Recipient-Id", id).GET().build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200 && ("en".equals(response.body()) || "fr".equals(response.body()))) {
                return response.body();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.io.IOException | IllegalArgumentException ignored) {
            // Use the caller's local fallback when the profile service is unavailable.
        }
        return null;
    }
}
