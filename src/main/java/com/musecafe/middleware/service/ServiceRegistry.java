package com.musecafe.middleware.service;

import com.musecafe.common.NotFoundException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Generic type-keyed registry; never imports business modules (UML D1). */
public class ServiceRegistry {

    private Map<Class<?>, Object> services;

    public ServiceRegistry() {
        this.services = new HashMap<>();
    }

    public <T> void register(Class<T> type, T implementation) {
        services.put(Objects.requireNonNull(type, "type"), Objects.requireNonNull(implementation, "implementation"));
    }

    /** @throws NotFoundException if no implementation is registered for the type */
    public <T> T get(Class<T> type) {
        Object implementation = services.get(type);
        if (implementation == null) {
            throw new NotFoundException(type.getName(), null);
        }
        return type.cast(implementation);
    }
}
