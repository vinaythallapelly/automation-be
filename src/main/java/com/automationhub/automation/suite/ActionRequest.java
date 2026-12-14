package com.automationhub.automation.suite;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ActionRequest {

    private String actionCode;

    private String actionName;

    private ExecutionType executionType;
}