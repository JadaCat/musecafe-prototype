package com.musecafe.e2e;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * A minimal JSON client for the end-to-end tests: real HTTP requests to the running application (real Tomcat, real
 * servlet stack), exactly as a browser or the website would send them. No proxy is used.
 */
public final class ApiClient {

    /** One HTTP response: status, headers and the parsed JSON body (null for an empty body). */
    public record Result(int status, JsonNode body, java.net.http.HttpHeaders headers) {

        /** The {@code data} member of a success envelope. */
        public JsonNode data() {
            return body.get("data");
        }

        /** The {@code error.message} of an error envelope. */
        public String errorMessage() {
            return body.at("/error/message").asText();
        }

        @Override
        public String toString() {
            return status + " " + body;
        }
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    private final String baseUrl;
    private final HttpClient http = HttpClient.newBuilder()
            .proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    public ApiClient(int port) {
        this.baseUrl = "http://localhost:" + port;
    }

    public Result get(String path, String token) {
        return send("GET", path, token, null, Map.of());
    }

    public Result post(String path, String token, String jsonBody) {
        return send("POST", path, token, jsonBody, Map.of());
    }

    public Result post(String path, String token, String jsonBody, Map<String, String> headers) {
        return send("POST", path, token, jsonBody, headers);
    }

    public Result put(String path, String token, String jsonBody) {
        return send("PUT", path, token, jsonBody, Map.of());
    }

    public Result delete(String path, String token) {
        return send("DELETE", path, token, null, Map.of());
    }

    private Result send(String method, String path, String token, String jsonBody, Map<String, String> headers) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(30))
                .method(method, jsonBody == null ? HttpRequest.BodyPublishers.noBody()
                                                 : HttpRequest.BodyPublishers.ofString(jsonBody));
        if (jsonBody != null) {
            request.header("Content-Type", "application/json");
        }
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        headers.forEach(request::header);
        try {
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode body = response.body() == null || response.body().isBlank() ? null : JSON.readTree(response.body());
            return new Result(response.statusCode(), body, response.headers());
        } catch (IOException e) {
            throw new IllegalStateException(method + " " + path + " failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
