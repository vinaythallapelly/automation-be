package com.automationhub.playwright.util;

import com.microsoft.playwright.Page;
import org.springframework.stereotype.Component;

@Component
public class LogUtil {

    public void enableConsoleLogs(Page page) {
        // Intentionally empty: browser console spam is not stored on the run and only clutters stdout.
    }

    public void enablePageErrors(Page page) {
        // Intentionally empty: page errors surface through failed steps / screenshots.
    }
}
