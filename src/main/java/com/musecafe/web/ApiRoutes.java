package com.musecafe.web;

import com.musecafe.middleware.routing.BaseController;
import com.musecafe.middleware.routing.RequestRouter;
import com.musecafe.middleware.routing.Route;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.http.server.PathContainer;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * The HTTP route table for {@code /api/**} (Milestone 2, P1).
 * <p>
 * The existing {@link Route} matches paths exactly, so it cannot hold path variables such as
 * {@code /api/orders/{orderId}}. Instead of changing it, each route is registered in the {@link RequestRouter}
 * under its <em>template</em> string, and this table resolves an incoming path to that template (extracting the
 * variables) before dispatch. {@code Route} and {@code RequestRouter} are unchanged.
 */
public class ApiRoutes {

    /** One registered template. */
    private record Entry(String method, String template, PathPattern pattern) {
    }

    /** Outcome of resolving a request against the table. */
    public sealed interface Resolution permits Matched, MethodNotAllowed, NoRoute {
    }

    /** A route matched: dispatch with {@code template} as the path and {@code variables} as extra parameters. */
    public record Matched(String template, Map<String, String> variables) implements Resolution {
    }

    /** The path exists but not for this HTTP method. */
    public record MethodNotAllowed(Set<String> allowedMethods) implements Resolution {
    }

    /** No template matches the path. */
    public record NoRoute() implements Resolution {
    }

    private final RequestRouter router;
    private final PathPatternParser parser = new PathPatternParser();
    private final List<Entry> entries = new CopyOnWriteArrayList<>();

    public ApiRoutes(RequestRouter router) {
        this.router = Objects.requireNonNull(router, "router");
    }

    /**
     * Registers {@code method template} for the controller action, in this table and in the {@link RequestRouter}.
     *
     * @throws IllegalArgumentException if the same method and template are already registered
     */
    public void register(String method, String template, BaseController controller, String action) {
        String normalisedMethod = Objects.requireNonNull(method, "method").toUpperCase(Locale.ROOT);
        Objects.requireNonNull(template, "template");
        for (Entry entry : entries) {
            if (entry.method().equals(normalisedMethod) && entry.template().equals(template)) {
                throw new IllegalArgumentException("Route already registered: " + normalisedMethod + " " + template);
            }
        }
        PathPattern pattern = parser.parse(template);
        router.registerRoute(new Route(normalisedMethod, template, controller, action));
        entries.add(new Entry(normalisedMethod, template, pattern));
    }

    public Resolution resolve(String method, String path) {
        String normalisedMethod = method == null ? "" : method.toUpperCase(Locale.ROOT);
        PathContainer container = PathContainer.parsePath(path == null ? "" : path);
        Set<String> allowed = new TreeSet<>();
        for (Entry entry : entries) {
            Optional<PathPattern.PathMatchInfo> match = Optional.ofNullable(entry.pattern().matchAndExtract(container));
            if (match.isEmpty()) {
                continue;
            }
            if (entry.method().equals(normalisedMethod)) {
                return new Matched(entry.template(), Map.copyOf(match.get().getUriVariables()));
            }
            allowed.add(entry.method());
        }
        return allowed.isEmpty() ? new NoRoute() : new MethodNotAllowed(Set.copyOf(allowed));
    }
}
