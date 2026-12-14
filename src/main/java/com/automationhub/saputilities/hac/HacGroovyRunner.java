package com.automationhub.saputilities.hac;

import com.automationhub.commerce.CommerceProperties;
import com.automationhub.config.UatCredentialResolver;
import com.automationhub.config.UatProperties;
import com.automationhub.playwright.actions.hac.HacActions;
import com.automationhub.playwright.browser.BrowserFactory;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import lombok.Builder;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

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
        return withPage(run, (page, hacUrl, user, password, timeout) ->
                hacActions.executeGroovy(page, run.getScript(), hacUrl, run.isCommit(), timeout, user, password));
    }

    public String importImpex(Run run) {
        return withPage(run, (page, hacUrl, user, password, timeout) ->
                hacActions.importImpex(page, run.getScript(), hacUrl, run.isCommit(), user, password, timeout));
    }

    public String flexibleSearch(Run run) {
        return withPage(run, (page, hacUrl, user, password, timeout) ->
                hacActions.flexibleSearch(page, run.getScript(), hacUrl));
    }

    @FunctionalInterface
    private interface HacWork {
        String run(Page page, String hacUrl, String user, String password, int timeout);
    }

    private String withPage(Run run, HacWork work) {
        String hacUrl = resolveHacUrl(run.getEnv(), run.getHacUrl());
        String[] defaults = defaultHacCreds(run.getEnv(), hacUrl);
        String user = first(run.getUsername(), defaults[0], credentials.hacUser(null));
        String password = first(run.getPassword(), defaults[1], credentials.hacPassword(null));
        // Remote HAC never accepts local admin/nimda — correct mismatched FE defaults.
        if (!isLocalHacHost(hacUrl) && "admin".equalsIgnoreCase(user)) {
            user = defaults[0];
            password = first(run.getPassword(), defaults[1], credentials.hacPassword(null));
            if ("nimda".equals(password) || !StringUtils.hasText(run.getPassword())) {
                password = defaults[1];
            }
        }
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

    /** Localhost HAC (or local env with no URL) → admin/nimda; remote → thallapelly.vinay. */
    private String[] defaultHacCreds(String env, String hacUrl) {
        boolean local = StringUtils.hasText(hacUrl) ? isLocalHacHost(hacUrl) : isLocalEnv(env);
        if (local) {
            return new String[]{"admin", "nimda"};
        }
        String remoteUser = first(uatProperties.getHac().getUsername(), "thallapelly.vinay");
        String remotePass = first(uatProperties.getHac().getPassword(), "thallapelly.vinay");
        return new String[]{remoteUser, remotePass};
    }

    private boolean isLocalEnv(String env) {
        String key = env == null ? "" : env.trim().toLowerCase();
        return key.isEmpty() || "local".equals(key) || "localhost".equals(key);
    }

    private boolean isLocalHacHost(String hacUrl) {
        if (!StringUtils.hasText(hacUrl)) {
            return false;
        }
        try {
            java.net.URI uri = java.net.URI.create(hacUrl.trim());
            String host = uri.getHost();
            if (host == null) {
                return hacUrl.toLowerCase().contains("localhost") || hacUrl.contains("127.0.0.1");
            }
            String h = host.toLowerCase();
            return "localhost".equals(h) || "127.0.0.1".equals(h) || "::1".equals(h) || h.endsWith(".local");
        } catch (Exception ex) {
            String lower = hacUrl.toLowerCase();
            return lower.contains("localhost") || lower.contains("127.0.0.1");
        }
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
