package com.musecafe.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.musecafe.middleware.routing.Request;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/** HTTP request → {@link Request}: parameter sources and precedence, body rules, bearer token. */
class ApiRequestMapperTest {

    private final ApiRequestMapper mapper = new ApiRequestMapper(new ObjectMapper());

    private static MockHttpServletRequest json(String method, String body) {
        MockHttpServletRequest http = new MockHttpServletRequest(method, "/api/x");
        http.setContentType("application/json");
        http.setContent(body.getBytes(StandardCharsets.UTF_8));
        return http;
    }

    @Test
    void flatJsonValuesBecomeStringParametersWithExactDecimals() {
        Request request = mapper.toRequest(json("post", "{\"email\":\"a@b.c\",\"quantity\":2,\"price\":4.50,"
                + "\"available\":true,\"note\":null}"), "/api/x", Map.of());

        assertEquals("POST", request.getMethod());
        assertEquals("/api/x", request.getPath());
        assertEquals(Map.of("email", "a@b.c", "quantity", "2", "price", "4.50", "available", "true"),
                request.getParameters(), "null fields are treated as absent");
    }

    @Test
    void pathVariablesOverrideBodyAndQueryWhichBodyOverrides() {
        MockHttpServletRequest http = json("PUT", "{\"orderId\":\"from-body\",\"quantity\":\"3\"}");
        http.addParameter("orderId", "from-query");
        http.addParameter("quantity", "1");
        http.addParameter("sort", "newest");

        Request request = mapper.toRequest(http, "/api/orders/{orderId}", Map.of("orderId", "from-path"));

        assertEquals("from-path", request.getParameter("orderId"), "a path variable can never be overridden");
        assertEquals("3", request.getParameter("quantity"), "the body overrides the query string");
        assertEquals("newest", request.getParameter("sort"));
    }

    @Test
    void formPostsAreReadFromTheServletParameters() {
        MockHttpServletRequest http = new MockHttpServletRequest("POST", "/api/auth/login");
        http.setContentType("application/x-www-form-urlencoded");
        http.addParameter("email", "a@b.c");
        http.addParameter("password", "pw");

        assertEquals(Map.of("email", "a@b.c", "password", "pw"),
                mapper.toRequest(http, "/api/auth/login", Map.of()).getParameters());
    }

    @Test
    void invalidBodiesAreRejectedWithTheRightStatus() {
        assertStatus(400, json("POST", "{\"cart\":{\"item\":1}}"));          // nested object
        assertStatus(400, json("POST", "{\"items\":[1,2]}"));                // array value
        assertStatus(400, json("POST", "[1,2]"));                            // root is not an object
        assertStatus(400, json("POST", "{\"email\":"));                      // malformed

        MockHttpServletRequest text = new MockHttpServletRequest("POST", "/api/x");
        text.setContentType("text/plain");
        text.setContent("email=a@b.c".getBytes(StandardCharsets.UTF_8));
        assertStatus(415, text);

        assertStatus(413, json("POST", "{\"a\":\"" + "x".repeat(ApiRequestMapper.MAX_BODY_BYTES) + "\"}"));

        MockHttpServletRequest repeated = new MockHttpServletRequest("GET", "/api/x");
        repeated.addParameter("id", "1", "2");
        assertStatus(400, repeated);
    }

    @Test
    void emptyBodyAndJsonNullBodyMeanNoParameters() {
        assertEquals(Map.of(), mapper.toRequest(new MockHttpServletRequest("GET", "/api/me"), "/api/me", Map.of())
                .getParameters());
        assertEquals(Map.of(), mapper.toRequest(json("POST", "null"), "/api/x", Map.of()).getParameters());
    }

    @Test
    void bearerTokenIsReadCaseInsensitivelyAndOtherSchemesAreIgnored() {
        assertEquals("abc", ApiRequestMapper.bearerToken(withAuthorization("Bearer abc")));
        assertEquals("abc", ApiRequestMapper.bearerToken(withAuthorization("  bearer   abc  ")));
        assertNull(ApiRequestMapper.bearerToken(withAuthorization("Basic dXNlcjpwdw==")));
        assertNull(ApiRequestMapper.bearerToken(withAuthorization("Bearer ")));
        assertNull(ApiRequestMapper.bearerToken(withAuthorization("Bearerabc")));
        assertNull(ApiRequestMapper.bearerToken(new MockHttpServletRequest("GET", "/api/me")));

        MockHttpServletRequest http = withAuthorization("Bearer tok-1");
        assertEquals("tok-1", mapper.toRequest(http, "/api/me", Map.of()).getSessionToken());
    }

    @Test
    void theIdempotencyKeyComesOnlyFromItsHeader() {
        MockHttpServletRequest http = json("POST", "{\"idempotencyKey\":\"from-body\",\"cardToken\":\"tok_visa\"}");
        http.addParameter("idempotencyKey", "from-query");
        assertNull(mapper.toRequest(http, "/api/checkout", Map.of()).getParameter("idempotencyKey"),
                "body and query values are discarded");

        MockHttpServletRequest withHeader = json("POST", "{\"idempotencyKey\":\"from-body\",\"cardToken\":\"tok_visa\"}");
        withHeader.addHeader("Idempotency-Key", "  key-123  ");             // a body can be read only once
        Request request = mapper.toRequest(withHeader, "/api/checkout", Map.of());
        assertEquals("key-123", request.getParameter("idempotencyKey"));
        assertEquals("tok_visa", request.getParameter("cardToken"));
    }

    private static MockHttpServletRequest withAuthorization(String value) {
        MockHttpServletRequest http = new MockHttpServletRequest("GET", "/api/me");
        http.addHeader("Authorization", value);
        return http;
    }

    private void assertStatus(int status, MockHttpServletRequest http) {
        ApiRequestException e = assertThrows(ApiRequestException.class, () -> mapper.toRequest(http, "/api/x", Map.of()));
        assertEquals(status, e.getStatus(), e.getMessage());
    }
}
