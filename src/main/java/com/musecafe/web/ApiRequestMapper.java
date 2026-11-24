package com.musecafe.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.musecafe.middleware.routing.Request;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Turns an HTTP request into the existing presentation-tier {@link Request} (Milestone 2, P1).
 * <p>
 * Parameters are merged in this order, later sources winning: query string (and form fields), then a flat JSON
 * object body, then path variables. A path variable such as {@code orderId} therefore can never be overridden by the
 * body or the query string. {@code Request} holds string values only, so a JSON body must be one flat object whose
 * values are strings, numbers, booleans or null; numbers keep their exact decimal text (for example {@code 4.50}).
 * The session token is read from {@code Authorization: Bearer <token>}. The {@code Idempotency-Key} header (P5)
 * becomes the {@code idempotencyKey} parameter and overrides any body or query value of that name.
 */
public class ApiRequestMapper {

    static final int MAX_BODY_BYTES = 64 * 1024;
    static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    static final String IDEMPOTENCY_KEY_PARAMETER = "idempotencyKey";

    private final ObjectMapper objectMapper;

    public ApiRequestMapper(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper").copy()
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                // Keep the exact decimal text: the default tree model would turn 4.50 into 4.5.
                .setNodeFactory(JsonNodeFactory.withExactBigDecimals(true));
    }

    /**
     * @param dispatchPath the path handed to the router (the matched route template, or the raw path if none matched)
     * @param pathVariables variables extracted from the path; they take precedence over every other source
     * @throws ApiRequestException for a malformed or unsupported body, or an ambiguous repeated parameter
     */
    public Request toRequest(HttpServletRequest http, String dispatchPath, Map<String, String> pathVariables) {
        Map<String, String> parameters = new LinkedHashMap<>();
        // getParameterMap() holds the query string and, for form posts, the form fields.
        for (Map.Entry<String, String[]> entry : http.getParameterMap().entrySet()) {
            String[] values = entry.getValue();
            if (values.length > 1) {
                throw new ApiRequestException(400, "Parameter given more than once: " + entry.getKey());
            }
            parameters.put(entry.getKey(), values.length == 0 ? "" : values[0]);
        }
        if (!isFormPost(http)) {
            parameters.putAll(readJsonBody(http));
        }
        parameters.remove(IDEMPOTENCY_KEY_PARAMETER);       // only ever from the header
        String idempotencyKey = http.getHeader(IDEMPOTENCY_KEY_HEADER);
        if (idempotencyKey != null) {
            parameters.put(IDEMPOTENCY_KEY_PARAMETER, idempotencyKey.trim());
        }
        parameters.putAll(pathVariables);
        return new Request(http.getMethod().toUpperCase(Locale.ROOT), dispatchPath, parameters, bearerToken(http));
    }

    /** @return the bearer token, or null if the header is absent, uses another scheme, or is empty */
    static String bearerToken(HttpServletRequest http) {
        String header = http.getHeader("Authorization");
        if (header == null) {
            return null;
        }
        String trimmed = header.trim();
        if (trimmed.length() < 7 || !trimmed.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return null;
        }
        String token = trimmed.substring(7).trim();
        return token.isEmpty() ? null : token;
    }

    private static boolean isFormPost(HttpServletRequest http) {
        String type = http.getContentType();
        return type != null && type.toLowerCase(Locale.ROOT).startsWith("application/x-www-form-urlencoded");
    }

    private static boolean isJson(String contentType) {
        if (contentType == null) {
            return false;
        }
        String type = contentType.toLowerCase(Locale.ROOT).split(";", 2)[0].trim();
        return type.equals("application/json") || type.endsWith("+json");
    }

    private Map<String, String> readJsonBody(HttpServletRequest http) {
        byte[] body = readBody(http);
        if (body.length == 0) {
            return Map.of();
        }
        if (!isJson(http.getContentType())) {
            throw new ApiRequestException(415, "Request body must be application/json");
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(new String(body, StandardCharsets.UTF_8));
        } catch (JsonProcessingException e) {
            throw new ApiRequestException(400, "Malformed JSON body");
        }
        if (root == null || root.isNull() || root.isMissingNode()) {
            return Map.of();
        }
        if (!root.isObject()) {
            throw new ApiRequestException(400, "JSON body must be an object");
        }
        Map<String, String> values = new LinkedHashMap<>();
        Iterator<Map.Entry<String, JsonNode>> fields = root.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            JsonNode value = field.getValue();
            if (value.isNull()) {
                continue;                                    // absent and null are the same to a controller
            }
            if (value.isContainerNode()) {
                throw new ApiRequestException(400, "JSON field must be a string, number or boolean: " + field.getKey());
            }
            values.put(field.getKey(), value.isBigDecimal() ? value.decimalValue().toPlainString() : value.asText());
        }
        return values;
    }

    private static byte[] readBody(HttpServletRequest http) {
        try (InputStream in = http.getInputStream()) {
            byte[] body = in.readNBytes(MAX_BODY_BYTES + 1);
            if (body.length > MAX_BODY_BYTES) {
                throw new ApiRequestException(413, "Request body too large");
            }
            return body;
        } catch (IOException e) {
            throw new ApiRequestException(400, "Unreadable request body");
        }
    }
}
