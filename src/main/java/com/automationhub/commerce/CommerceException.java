package com.automationhub.commerce;

public class CommerceException extends RuntimeException {
    public CommerceException(String message) {
        super(message);
    }

    public CommerceException(String message, Throwable cause) {
        super(message, cause);
    }
}
