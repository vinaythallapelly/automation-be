package com.automationhub.execution;

public class SkipStepException extends RuntimeException {

    public SkipStepException(String reason) {
        super(reason);
    }
}
