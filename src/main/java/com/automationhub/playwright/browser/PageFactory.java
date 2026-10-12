package com.automationhub.playwright.browser;

import com.microsoft.playwright.*;
import org.springframework.stereotype.Component;

@Component
public class PageFactory {

    public Page createPage(
            BrowserContext context) {

        Page page = context.newPage();

        page.setDefaultTimeout(15_000);

        page.setDefaultNavigationTimeout(30_000);

        return page;
    }
}