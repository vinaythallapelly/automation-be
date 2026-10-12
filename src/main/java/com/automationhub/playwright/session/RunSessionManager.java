package com.automationhub.playwright.session;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RunSessionManager {

    /**
     * Active runtime sessions
     */
    private final Map<String, RunSession> sessions =
            new ConcurrentHashMap<>();

    public void addSession(
            String runId,
            RunSession session) {

        sessions.put(runId, session);
    }

    public RunSession getSession(String runId) {

        return sessions.get(runId);
    }

    public void removeSession(String runId) {

        sessions.remove(runId);
    }
}