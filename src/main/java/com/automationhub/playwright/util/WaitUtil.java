package com.automationhub.playwright.util;

import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.LoadState;
import org.springframework.stereotype.Component;

@Component
public class WaitUtil {

    public void waitForPageLoad(Page page) {
        waitForSettled(page, 10_000);
    }

    public void waitForSettled(Page page, int timeoutMs) {
        if (page == null || page.isClosed()) {
            return;
        }
        try {
            page.waitForLoadState(LoadState.LOAD,
                    new Page.WaitForLoadStateOptions().setTimeout(timeoutMs));
        } catch (Exception ignored) {
            // SPA/AEM pages may not emit load; still pause for paint below
        }
        try {
            page.waitForLoadState(LoadState.DOMCONTENTLOADED,
                    new Page.WaitForLoadStateOptions().setTimeout(Math.min(timeoutMs, 5_000)));
        } catch (Exception ignored) {
            // already on the page
        }
    }

    public void waitSeconds(int seconds) {
        waitMillis(seconds * 1000L);
    }

    public void waitMillis(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
