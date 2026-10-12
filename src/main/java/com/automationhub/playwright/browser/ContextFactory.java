package com.automationhub.playwright.browser;

import com.automationhub.config.UatCredentialResolver;
import com.automationhub.config.UatProperties;
import com.automationhub.entity.TestRun;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.options.HttpCredentials;
import com.microsoft.playwright.options.HttpCredentialsSend;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class ContextFactory {

    private static final Logger LOG = LoggerFactory.getLogger(ContextFactory.class);

    private final UatCredentialResolver credentials;
    private final UatProperties uatProperties;

    public BrowserContext createContext(Browser browser, TestRun run) {
        String runId = run != null ? run.getRunId() : "unknown";
        Path videoDir = Paths.get("artifacts/videos/" + runId);
        try {
            Files.createDirectories(videoDir);
        } catch (Exception ex) {
            LOG.warn("Could not create video directory {}: {}", videoDir, ex.getMessage());
        }

        Browser.NewContextOptions options =
                new Browser.NewContextOptions()
                        .setViewportSize(1400, 1000)
                        .setIgnoreHTTPSErrors(true)
                        .setRecordVideoDir(videoDir)
                        .setRecordVideoSize(1400, 1000);

        String user = credentials.httpBasicUser(run);
        String password = credentials.httpBasicPassword(run);
        boolean hasBasic = StringUtils.hasText(user) && StringUtils.hasText(password);
        if (hasBasic) {
            String origin = originOf(uatProperties.getStorefront().getBaseUrl());
            options.setHttpCredentials(new HttpCredentials(user, password)
                    .setOrigin(origin)
                    .setSend(HttpCredentialsSend.ALWAYS));
            LOG.info("Playwright HTTP basic attached for {} as {}", origin, user);
        } else {
            LOG.warn("Playwright HTTP basic is empty; UAT2 will show the Sign in dialog");
        }

        if (run != null) {
            LOG.info("Recording Playwright video under artifacts/videos/{}", run.getRunId());
        }

        BrowserContext context = browser.newContext(options);
        if (hasBasic) {
            attachStorefrontBasicHeader(context, user, password);
        }
        return context;
    }

    private void attachStorefrontBasicHeader(BrowserContext context, String user, String password) {
        String token = Base64.getEncoder()
                .encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
        context.route("https://uat2.ishopchangi.com/**", route -> {
            Map<String, String> headers = new LinkedHashMap<>(route.request().headers());
            headers.put("Authorization", "Basic " + token);
            route.resume(new Route.ResumeOptions().setHeaders(headers));
        });
    }

    static String originOf(String url) {
        if (!StringUtils.hasText(url)) {
            return "https://uat2.ishopchangi.com";
        }
        int scheme = url.indexOf("://");
        if (scheme < 0) {
            return url;
        }
        int path = url.indexOf('/', scheme + 3);
        return path < 0 ? url : url.substring(0, path);
    }
}
