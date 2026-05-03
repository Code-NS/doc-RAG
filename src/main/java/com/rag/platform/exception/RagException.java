package com.rag.platform.exception;

import org.springframework.http.HttpStatus;

public class RagException extends RuntimeException {

    private final HttpStatus status;

    public RagException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public RagException(HttpStatus status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    public HttpStatus getStatus() { return status; }

    public static RagException badRequest(String msg) { return new RagException(HttpStatus.BAD_REQUEST, msg); }
    public static RagException notFound(String msg)   { return new RagException(HttpStatus.NOT_FOUND, msg); }
    public static RagException internal(String msg, Throwable t) { return new RagException(HttpStatus.INTERNAL_SERVER_ERROR, msg, t); }
    public static RagException upstream(String msg, Throwable t) { return new RagException(HttpStatus.BAD_GATEWAY, msg, t); }
}
