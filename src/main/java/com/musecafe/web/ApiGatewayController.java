package com.musecafe.web;

import com.musecafe.middleware.routing.Request;
import com.musecafe.middleware.routing.RequestRouter;
import com.musecafe.middleware.routing.Response;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The single Spring MVC entry point for {@code /api/**} (Milestone 2, P1): the HTTP adapter in front of the existing
 * front controller.
 * <p>
 * Every API request is resolved by {@link ApiRoutes}, mapped by {@link ApiRequestMapper} and handed to
 * {@link RequestRouter#dispatch(Request)}; no request reaches a controller any other way, so the router's
 * request-boundary transaction cleanup applies to all of them. An {@link Error} from dispatch propagates (after that
 * cleanup) and Spring answers 500.
 * <p>
 * Response envelope: success {@code {"data": ...}} ({@code 201} for created resources, with {@code {"id": ...}});
 * failure {@code {"error": {"status": n, "message": "..."}}}. A 401 carries {@code WWW-Authenticate: Bearer}.
 */
@RestController
public class ApiGatewayController {

    private final ApiRoutes routes;
    private final ApiRequestMapper requestMapper;
    private final RequestRouter router;

    public ApiGatewayController(ApiRoutes routes, ApiRequestMapper requestMapper, RequestRouter router) {
        this.routes = Objects.requireNonNull(routes, "routes");
        this.requestMapper = Objects.requireNonNull(requestMapper, "requestMapper");
        this.router = Objects.requireNonNull(router, "router");
    }

    @RequestMapping(path = {"/api", "/api/**"}, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> handle(HttpServletRequest http) {
        String path = http.getRequestURI().substring(http.getContextPath().length());
        ApiRoutes.Resolution resolution = routes.resolve(http.getMethod(), path);

        if (resolution instanceof ApiRoutes.MethodNotAllowed notAllowed) {
            return ResponseEntity.status(405)
                    .header(HttpHeaders.ALLOW, String.join(", ", notAllowed.allowedMethods()))
                    .body(error(405, "Method " + http.getMethod() + " not allowed for " + path));
        }
        String dispatchPath = path;
        Map<String, String> variables = Map.of();
        if (resolution instanceof ApiRoutes.Matched matched) {
            dispatchPath = matched.template();
            variables = matched.variables();
        }
        // NoRoute: dispatch the raw path anyway, so the router produces its standard 404.

        Request request;
        try {
            request = requestMapper.toRequest(http, dispatchPath, variables);
        } catch (ApiRequestException e) {
            return ResponseEntity.status(e.getStatus()).body(error(e.getStatus(), e.getMessage()));
        }
        return toHttp(router.dispatch(request));
    }

    static ResponseEntity<Map<String, Object>> toHttp(Response response) {
        int status = response.getStatusCode();
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status);
        if (status == 401) {
            builder.header(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        if (!response.isSuccess()) {
            return builder.body(error(status, response.getMessage()));
        }
        Object data = response.getBody();
        if (status == 201) {
            Map<String, Object> created = new LinkedHashMap<>();
            created.put("id", data);
            data = created;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("data", data);
        return builder.body(body);
    }

    private static Map<String, Object> error(int status, String message) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("status", status);
        error.put("message", message);
        return Map.of("error", error);
    }
}
