package com.musecafe.middleware.routing;

import java.util.Objects;

/** Maps an HTTP-style method and path to a controller action (UML D1). */
public class Route {

    private String method;
    private String path;
    private BaseController controller;
    private String action;

    public Route(String method, String path, BaseController controller, String action) {
        this.method = Objects.requireNonNull(method, "method");
        this.path = Objects.requireNonNull(path, "path");
        this.controller = Objects.requireNonNull(controller, "controller");
        this.action = Objects.requireNonNull(action, "action");
    }

    public boolean matches(String method, String path) {
        return this.method.equalsIgnoreCase(method) && this.path.equals(path);
    }

    public String getMethod() {
        return method;
    }

    public String getPath() {
        return path;
    }

    public BaseController getController() {
        return controller;
    }

    public String getAction() {
        return action;
    }
}
