package com.automationhub.service;

import com.automationhub.config.CommerceProperties;
import com.automationhub.config.UatCredentialResolver;
import com.automationhub.config.UatProperties;
import com.automationhub.playwright.actions.HacActions;
import com.automationhub.playwright.browser.BrowserFactory;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import lombok.Builder;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class HacGroovyRunner {

    private final CommerceProperties commerceProperties;
    private final UatProperties uatProperties;
    private final UatCredentialResolver credentials;
    private final HacActions hacActions;
    private final BrowserFactory browserFactory;

    public String resolveHacUrl(String env, String override) {
        if (StringUtils.hasText(override)) {
            return trimSlash(override.trim());
        }
        String key = env == null ? "local" : env.trim().toLowerCase();
        try {
            CommerceProperties.Target target = commerceProperties.require(key);
            if (StringUtils.hasText(target.getHacUrl())) {
                return trimSlash(target.getHacUrl());
            }
            if ("uat".equals(key) || "uat2".equals(key)) {
                return trimSlash(uatProperties.getHac().getUrl());
            }
            if (StringUtils.hasText(target.getHostBase())) {
                return trimSlash(target.getHostBase()) + "/hac";
            }
        } catch (RuntimeException ignored) {
            // fall through
        }
        return trimSlash(uatProperties.getHac().getUrl());
    }

    public String execute(Run run) {
        return withPage(run, (page, hacUrl, user, password, timeout) -> {
            log.info("HAC groovy env={} hac={} commit={} headless={} timeout={}s",
                    run.getEnv(), hacUrl, run.isCommit(), run.isHeadless(), timeout);
            return hacActions.executeGroovy(page, run.getScript(), hacUrl, run.isCommit(), timeout, user, password);
        });
    }

    public String importImpex(Run run) {
        return withPage(run, (page, hacUrl, user, password, timeout) -> {
            log.info("HAC impex env={} hac={} codeExecution={} headless={} timeout={}s",
                    run.getEnv(), hacUrl, run.isCommit(), run.isHeadless(), timeout);
            return hacActions.importImpex(page, run.getScript(), hacUrl, run.isCommit(), user, password, timeout);
        });
    }

    public String flexibleSearch(Run run) {
        return withPage(run, (page, hacUrl, user, password, timeout) -> {
            log.info("HAC flexsearch env={} hac={} headless={}", run.getEnv(), hacUrl, run.isHeadless());
            return hacActions.flexibleSearch(page, run.getScript(), hacUrl);
        });
    }

    @FunctionalInterface
    private interface HacWork {
        String run(Page page, String hacUrl, String user, String password, int timeout);
    }

    private String withPage(Run run, HacWork work) {
        String hacUrl = resolveHacUrl(run.getEnv(), run.getHacUrl());
        String user = first(run.getUsername(), credentials.hacUser(null));
        String password = first(run.getPassword(), credentials.hacPassword(null));
        int timeout = run.getTimeoutSeconds() < 30 ? 90 : run.getTimeoutSeconds();
        try (Playwright playwright = browserFactory.createPlaywright()) {
            Browser browser = browserFactory.launchBrowser(playwright, run.isHeadless(), uatProperties.getPlaywrightSlowMo());
            BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                    .setIgnoreHTTPSErrors(true)
                    .setViewportSize(1400, 1000));
            Page page = context.newPage();
            hacActions.open(page, hacUrl);
            hacActions.login(page, user, password);
            String output = work.run(page, hacUrl, user, password, timeout);
            context.close();
            browser.close();
            return output;
        }
    }

    private String first(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return value;
            }
        }
        return "";
    }

    private String trimSlash(String url) {
        if (!StringUtils.hasText(url)) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    @Getter
    @Builder
    public static class Run {
        private final String env;
        private final String hacUrl;
        private final String username;
        private final String password;
        private final String script;
        private final boolean commit;
        private final boolean headless;
        private final int timeoutSeconds;
    }
}
