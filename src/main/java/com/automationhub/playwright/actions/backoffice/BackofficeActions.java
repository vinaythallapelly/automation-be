package com.automationhub.playwright.actions.backoffice;

import com.automationhub.config.UatProperties;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.LoadState;
import com.microsoft.playwright.options.WaitForSelectorState;
import com.microsoft.playwright.options.WaitUntilState;

import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
@RequiredArgsConstructor
public class BackofficeActions {

    private final UatProperties uatProperties;

    public void open(Page page) {
        open(page, uatProperties.getBackoffice().getUrl());
    }

    public void open(Page page, String backofficeUrl) {
        String url = StringUtils.hasText(backofficeUrl) ? backofficeUrl.trim() : uatProperties.getBackoffice().getUrl();
        if (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        page.navigate(url, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
        if (page.url().contains("okta") || page.content().toLowerCase().contains("okta")) {
            throw new RuntimeException("Backoffice redirected to Okta SSO. Use HAC Flexible Search as the catalog fallback, or provide a form-login UAT Backoffice.");
        }
    }

    public void login(Page page) {
        login(page, uatProperties.getBackoffice().getUsername(), uatProperties.getBackoffice().getPassword());
    }

    public void login(Page page, String username, String password) {
        if (!StringUtils.hasText(username) || !StringUtils.hasText(password)) {
            throw new RuntimeException("Backoffice credentials missing. Set backofficeUsername/backofficePassword on the Postman run, or UAT_BO_USER / UAT_BO_PASSWORD.");
        }
        Locator user = page.locator("input[name='j_username'], #j_username, input[type='text']").first();
        Locator pass = page.locator("input[name='j_password'], #j_password, input[type='password']").first();
        user.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE).setTimeout(20_000));
        user.fill(username);
        pass.fill(password);
        clickSignIn(page);
        waitUntilLoginSettles(page);
        boolean explorer = countSafe(page, ".z-tree, .yw-explorer-tree, .yw-perspective-container") > 0;
        if (loginFormVisible(page) && !explorer) {
            throw new RuntimeException("Backoffice login failed for " + username + " on " + page.url()
                    + ". Local ImpEx users (emp.promo*) only exist on https://localhost:9002/backoffice, not DEV/UAT.");
        }
    }

    /**
     * SAP CX Backoffice login.zul uses a ZK “Sign In” button, not HTML type=submit.
     */
    void clickSignIn(Page page) {
        Locator signIn = page.getByRole(AriaRole.BUTTON,
                new Page.GetByRoleOptions().setName(Pattern.compile("Sign In|Sign in|Login|Log in")));
        Locator fallback = page.locator(
                "button:has-text('Sign In'), .z-button:has-text('Sign In'), #loginButton, "
                        + "button.login-btn, input[type='submit'], button[type='submit']");
        Locator button = signIn.or(fallback).first();
        try {
            button.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE).setTimeout(8_000));
            button.click();
        } catch (PlaywrightException ex) {
            page.locator("input[name='j_password'], #j_password, input[type='password']").first().press("Enter");
        }
    }

    private void waitUntilLoginSettles(Page page) {
        try {
            page.waitForURL(
                    url -> url != null && !url.contains("login.zul") && !url.contains("/login"),
                    new Page.WaitForURLOptions()
                            .setTimeout(45_000)
                            .setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
        } catch (PlaywrightException ignored) {
            // still on login, or already past it
        }
        try {
            page.waitForLoadState(LoadState.DOMCONTENTLOADED);
        } catch (PlaywrightException ignored) {
            // navigation replaced the document
        }
        page.waitForTimeout(1500);
    }

    private int countSafe(Page page, String selector) {
        for (int attempt = 0; attempt < 8; attempt++) {
            try {
                return page.locator(selector).count();
            } catch (PlaywrightException ex) {
                if (!destroyed(ex) || attempt == 7) {
                    throw ex;
                }
                page.waitForTimeout(400);
            }
        }
        return 0;
    }

    private boolean destroyed(PlaywrightException ex) {
        String message = ex.getMessage();
        return message != null && (message.contains("Execution context was destroyed")
                || message.contains("Target closed")
                || message.contains("most likely because of a navigation"));
    }

    public void logout(Page page) {
        if (loginFormVisible(page)) {
            return;
        }
        Locator menu = page.locator(".yw-user-profile, .yw-perspective-container .z-toolbarbutton, [title*='User'], .cng-user").first();
        if (menu.count() > 0) {
            menu.click();
            page.waitForTimeout(400);
        }
        Locator signOut = page.getByText("Sign Out").or(page.getByText("Logout")).or(page.getByText("Log Out"));
        if (signOut.count() > 0) {
            signOut.first().click();
            page.waitForTimeout(1500);
        }
        if (!loginFormVisible(page)) {
            page.navigate(page.url().split("\\?")[0], new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
        }
    }

    public boolean loginFormVisible(Page page) {
        return countSafe(page, "input[name='j_username'], #j_username, input[name='j_password']") > 0;
    }

    public String searchOffer(Page page, String offerCode) {
        Locator search = page.locator("input[placeholder*='Search'], input.yw-navigation-search, input[type='search']").first();
        if (search.count() == 0) {
            throw new RuntimeException("Backoffice search box not found");
        }
        search.fill(offerCode);
        search.press("Enter");
        page.waitForTimeout(2000);
        Locator match = page.getByText(offerCode);
        if (match.count() == 0) {
            throw new RuntimeException("Offer not found in Backoffice search: " + offerCode);
        }
        match.first().click();
        page.waitForTimeout(1500);
        return page.locator("body").innerText();
    }

    public String createReturn(Page page, String orderCode, boolean refundBcrs, int qty) {
        Locator search = page.locator("input[placeholder*='Search'], input.yw-navigation-search, input[type='search']").first();
        search.fill(orderCode);
        search.press("Enter");
        page.waitForTimeout(2000);
        page.getByText(orderCode).first().click();
        page.waitForTimeout(1500);
        Locator createReturn = page.getByText("Create Return");
        if (createReturn.count() == 0) {
            throw new RuntimeException("Create Return not available for order " + orderCode);
        }
        createReturn.first().click();
        page.waitForTimeout(1000);
        if (qty > 0) {
            Locator qtyInput = page.locator("input[name*='qty'], input[name*='quantity']").first();
            if (qtyInput.count() > 0) {
                qtyInput.fill(String.valueOf(qty));
            }
        }
        Locator refund = page.getByText("Refund BCRS");
        if (refund.count() > 0) {
            Locator checkbox = page.locator("input[type='checkbox']").first();
            if (refundBcrs && checkbox.count() > 0 && !checkbox.isChecked()) {
                checkbox.check();
            }
            if (!refundBcrs && checkbox.count() > 0 && checkbox.isChecked()) {
                checkbox.uncheck();
            }
        }
        page.locator("button:has-text('Confirm'), button:has-text('Create')").first().click();
        page.waitForTimeout(1500);
        return page.locator("body").innerText();
    }

    public boolean openSalesReport(Page page) {
        Locator report = page.getByText("Sales Report");
        if (report.count() == 0) {
            report = page.getByText("Master Sales");
        }
        if (report.count() == 0) {
            return false;
        }
        report.first().click();
        page.waitForTimeout(1500);
        return page.getByText("BCRS").count() > 0 || page.content().contains("BCRS");
    }
}
