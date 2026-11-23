package com.musecafe.middleware.routing;

import java.util.UUID;

/** A presentation-tier response; created only through the static factories (UML D1). */
public class Response {

    private int statusCode;
    private Object body;
    private String message;

    private Response(int statusCode, Object body, String message) {
        this.statusCode = statusCode;
        this.body = body;
        this.message = message;
    }

    public static Response ok(Object body) {
        return new Response(200, body, "OK");
    }

    public static Response created(UUID id) {
        return new Response(201, id, "Created");
    }

    public static Response error(int statusCode, String message) {
        return new Response(statusCode, null, message);
    }

    public boolean isSuccess() {
        return statusCode >= 200 && statusCode < 300;
    }

    public int getStatusCode() {
        return statusCode;
    }

    public Object getBody() {
        return body;
    }

    public String getMessage() {
        return message;
    }
}
