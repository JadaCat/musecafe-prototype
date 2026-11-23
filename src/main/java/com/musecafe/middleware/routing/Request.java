package com.musecafe.middleware.routing;

import com.musecafe.common.ValidationException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** An incoming presentation-tier request (UML D1). */
public class Request {

    private String method;
    private String path;
    private Map<String, String> parameters;
    private String sessionToken;

    public Request(String method, String path, Map<String, String> parameters, String sessionToken) {
        this.method = method;
        this.path = path;
        this.parameters = parameters == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
        this.sessionToken = sessionToken;
    }

    public String getParameter(String name) {
        return parameters.get(name);
    }

    /** @throws ValidationException if the parameter is missing or not a valid UUID */
    public UUID getUuidParameter(String name) {
        String value = parameters.get(name);
        if (value == null) {
            throw new ValidationException("Missing parameter: " + name);
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw new ValidationException("Invalid UUID for parameter " + name + ": " + value);
        }
    }

    public String getMethod() {
        return method;
    }

    public String getPath() {
        return path;
    }

    public Map<String, String> getParameters() {
        return parameters;
    }

    public String getSessionToken() {
        return sessionToken;
    }
}
