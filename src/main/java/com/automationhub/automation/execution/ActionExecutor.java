package com.automationhub.automation.execution;

import java.util.Set;

public interface ActionExecutor {

    Set<String> actionCodes();

    void execute(ActionExecutionContext context);
}
