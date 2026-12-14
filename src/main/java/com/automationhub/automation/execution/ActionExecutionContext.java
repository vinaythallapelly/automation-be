package com.automationhub.automation.execution;

import com.automationhub.automation.suite.Action;
import com.automationhub.automation.run.RunStep;
import com.automationhub.automation.run.TestRun;
import com.automationhub.playwright.session.RunSession;
import lombok.Builder;
import lombok.Getter;

import java.util.LinkedHashMap;
import java.util.Map;

@Getter
@Builder
public class ActionExecutionContext {

    private final TestRun run;
    private final RunStep step;
    private final RunSession session;
    private final Action action;
    private final Map<String, Object> parameters;

    public Map<String, Object> runtime() {
        return session.getRuntimeData();
    }

    public void putRuntime(String key, Object value) {
        if (value != null) {
            session.getRuntimeData().put(key, value);
        }
    }

    public Object runtimeValue(String key) {
        return session.getRuntimeData().get(key);
    }

    public String param(String key) {
        return param(key, null);
    }

    public String param(String key, String defaultValue) {
        Object value = lookup(key);
        if (value == null) {
            return defaultValue;
        }
        return String.valueOf(value);
    }

    public boolean boolParam(String key, boolean defaultValue) {
        Object value = lookup(key);
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Boolean b) {
            return b;
        }
        return Boolean.parseBoolean(String.valueOf(value));
    }

    public int intParam(String key, int defaultValue) {
        Object value = lookup(key);
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Number n) {
            return n.intValue();
        }
        return Integer.parseInt(String.valueOf(value));
    }

    public double doubleParam(String key, double defaultValue) {
        Object value = lookup(key);
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        return Double.parseDouble(String.valueOf(value));
    }

    public Object lookup(String key) {
        if (parameters != null && parameters.containsKey(key) && parameters.get(key) != null) {
            return parameters.get(key);
        }
        if (session.getRuntimeData().containsKey(key)) {
            return session.getRuntimeData().get(key);
        }
        return null;
    }

    public Map<String, Object> allParams() {
        Map<String, Object> merged = new LinkedHashMap<>(session.getRuntimeData());
        if (parameters != null) {
            merged.putAll(parameters);
        }
        return merged;
    }
}
