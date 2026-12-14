package com.automationhub.automation.execution;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class ActionExecutorRegistry {

    private final Map<String, ActionExecutor> executors = new HashMap<>();

    public ActionExecutorRegistry(List<ActionExecutor> executorList) {
        for (ActionExecutor executor : executorList) {
            for (String code : executor.actionCodes()) {
                executors.put(code, executor);
            }
        }
    }

    public Optional<ActionExecutor> find(String actionCode) {
        if (actionCode == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(executors.get(actionCode));
    }

    public boolean supports(String actionCode) {
        return executors.containsKey(actionCode);
    }

    public int size() {
        return executors.size();
    }
}
