package com.automationhub.playwright.session;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import lombok.Getter;
import lombok.Setter;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Getter
@Setter
public class RunSession {

    private String runId;

    private Playwright playwright;

    private Browser browser;

    private BrowserContext context;

    /**
     * All open pages/tabs
     */
    private Map<String, Page> pages =
            new ConcurrentHashMap<>();

    /**
     * Current active page
     */
    private String activePageKey;

    /**
     * Shared runtime variables
     */
    private Map<String, Object> runtimeData =
            new ConcurrentHashMap<>();
}