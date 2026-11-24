package com.musecafe.web;

/** The HTTP request cannot be turned into a {@code Request} (malformed body, unsupported media type). */
@SuppressWarnings("serial")
public class ApiRequestException extends RuntimeException {

    private final int status;

    public ApiRequestException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }
}
