package com.automationhub.playwright.actions;

import com.automationhub.config.UatProperties;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.WaitUntilState;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
@RequiredArgsConstructor
public class BackofficeActions {

    private final UatProperties uatProperties;

    public void open(Page page) {
        page.navigate(uatProperties.getBackoffice().getUrl(),
                new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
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
        if (user.count() == 0 || pass.count() == 0) {
            throw new RuntimeException("Backoffice login form not found. If UAT uses Okta, HAC Groovy/FlexSearch is the fallback.");
        }
        user.fill(username);
        pass.fill(password);
        page.locator("button[type='submit'], input[type='submit']").first().click();
        page.waitForLoadState();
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
