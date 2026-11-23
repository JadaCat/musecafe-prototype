package com.musecafe.middleware.routing;

import com.musecafe.middleware.transaction.TransactionManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.logging.Logger;

/**
 * Front controller: dispatches requests to controllers and performs request-boundary
 * transaction cleanup (UML D1, v4.9 clarification C2 / D1-C1).
 */
public class RequestRouter {

    private static final Logger LOGGER = Logger.getLogger(RequestRouter.class.getName());

    private List<Route> routes;
    private final TransactionManager transactionManager;

    public RequestRouter(TransactionManager transactionManager) {
        this.transactionManager = Objects.requireNonNull(transactionManager, "transactionManager");
        this.routes = new ArrayList<>();
    }

    public void registerRoute(Route route) {
        routes.add(Objects.requireNonNull(route, "route"));
    }

    /**
     * Dispatches the request, then cleans up any transaction still bound to this thread.
     * <ul>
     *   <li>Leaked transaction rolled back: the response is replaced by a 500 stating that changes were rolled back.</li>
     *   <li>Cleanup itself fails (outcome unknown): a generic 500 is returned, with no claim about rollback.</li>
     * </ul>
     * Cleanup never commits.
     */
    public Response dispatch(Request request) {
        Optional<Route> route = findRoute(request);
        Response response;
        if (route.isEmpty()) {
            response = Response.error(404, "No route for " + request.getMethod() + " " + request.getPath());
        } else {
            Route target = route.get();
            try {
                response = target.getController().handle(request, target.getAction());
            } catch (RuntimeException e) {
                LOGGER.severe("Unhandled exception escaped controller for " + request.getPath() + ": " + e);
                response = Response.error(500, "Internal server error");
            }
        }

        try {
            boolean leaked = transactionManager.rollbackActiveTransaction();
            if (leaked) {
                LOGGER.severe("Leaked transaction rolled back at request boundary: "
                        + request.getMethod() + " " + request.getPath()
                        + route.map(r -> " action=" + r.getAction()).orElse(""));
                response = Response.error(500, "Request failed; changes were rolled back");
            }
        } catch (RuntimeException cleanupFailure) {
            LOGGER.severe("Transaction cleanup failed; rollback outcome unknown for "
                    + request.getMethod() + " " + request.getPath() + ": " + cleanupFailure);
            response = Response.error(500, "Internal server error");
        }
        return response;
    }

    private Optional<Route> findRoute(Request request) {
        return routes.stream()
                .filter(r -> r.matches(request.getMethod(), request.getPath()))
                .findFirst();
    }
}
