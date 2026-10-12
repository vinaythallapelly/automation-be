package com.automationhub.playwright.util;

import com.microsoft.playwright.Page;
import org.springframework.stereotype.Component;

@Component
public class LogUtil {

    public void enableConsoleLogs(Page page) {

        page.onConsoleMessage(msg -> {

            System.out.println(
                    "[BROWSER-CONSOLE] " +
                            msg.type() +
                            " -> " +
                            msg.text()
            );
        });
    }

    public void enablePageErrors(Page page) {

        page.onPageError(error -> {

            System.out.println(
                    "[PAGE-ERROR] " +
                            error
            );
        });
    }
}