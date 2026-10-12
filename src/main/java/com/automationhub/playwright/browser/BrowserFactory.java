package com.automationhub.playwright.browser;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class BrowserFactory {

    private static final Logger LOG = LoggerFactory.getLogger(BrowserFactory.class);
    private static final Object CREATE_LOCK = new Object();

    public Playwright createPlaywright() {
        synchronized (CREATE_LOCK) {
            return Playwright.create();
        }
    }

    public Browser launchBrowser(
            Playwright playwright,
            boolean headless,
            int slowMo) {

        LOG.info("Launching Chromium headless={} slowMo={}ms", headless, slowMo);
        return playwright.chromium().launch(
                new BrowserType.LaunchOptions()
                        .setHeadless(headless)
                        .setSlowMo(Math.max(slowMo, 0))
                        .setArgs(List.of(
                                "--disable-dev-shm-usage",
                                "--disable-gpu",
                                "--disable-background-networking"
                        ))
        );
    }
}
