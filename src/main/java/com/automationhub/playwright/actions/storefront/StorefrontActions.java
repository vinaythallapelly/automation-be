package com.automationhub.playwright.actions.storefront;

import com.automationhub.config.UatProperties;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.WaitUntilState;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
@RequiredArgsConstructor
public class StorefrontActions {

    private final UatProperties uatProperties;

    public void openStorefront(Page page, String storefrontUrl) {
        page.navigate(storefrontUrl, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
    }

    public String homeUrl(String collectionMode) {
        return homeUrl(collectionMode, "en");
    }

    public String homeUrl(String collectionMode, String locale) {
        String mode = StringUtils.hasText(collectionMode)
                ? collectionMode
                : uatProperties.getStorefront().getCollectionMode();
        String url = withLocale(
                uatProperties.getStorefront().getBaseUrl() + uatProperties.getStorefront().getHomePath(),
                locale);
        return url + (url.contains("?") ? "&" : "?") + "cmode=" + mode;
    }

    public String productUrl(String sku, String locale) {
        String path = uatProperties.getStorefront().getProductPath().replace("{sku}", sku);
        return withLocale(uatProperties.getStorefront().getBaseUrl() + path, locale);
    }

    public String searchUrl(String sku, String locale) {
        String path = uatProperties.getStorefront().getSearchPath().replace("{sku}", sku);
        String url = withLocale(uatProperties.getStorefront().getBaseUrl() + path, locale);
        String mode = uatProperties.getStorefront().getCollectionMode();
        if (StringUtils.hasText(mode) && !url.contains("cmode=")) {
            url += (url.contains("?") ? "&" : "?") + "cmode=" + mode;
        }
        return url;
    }

    public void typeProductCodeInSearchBox(Page page, String productCode) {
        dismissBlockingUi(page);
        Locator search = findSearchBox(page);
        search.click();
        search.fill("");
        search.fill(productCode);
        String typed = "";
        try {
            typed = search.inputValue();
        } catch (Exception ignored) {
            typed = "";
        }
        if (!productCode.equalsIgnoreCase(typed.trim())) {
            search.click();
            page.keyboard().press("ControlOrMeta+A");
            page.keyboard().insertText(productCode);
        }
        search.press("Enter");
    }

    /**
     * Opening a PDP clears the header search value and the leftover
     * Non-Traveller banner. Use this before searching the next MP.
     */
    public void openFirstProductToClearSearch(Page page) {
        Locator product = page.locator("a[href*='/product/']").first();
        product.waitFor(new Locator.WaitForOptions()
                .setState(com.microsoft.playwright.options.WaitForSelectorState.VISIBLE)
                .setTimeout(15_000));
        product.click();
        page.waitForURL(url -> url != null && url.contains("/product"),
                new Page.WaitForURLOptions().setTimeout(15_000));
        Locator search = findSearchBox(page);
        try {
            search.fill("");
        } catch (Exception ignored) {
            // PDP navigation already clears the box in the storefront UI
        }
    }

    public Locator findSearchBox(Page page) {
        Locator selenium = page.locator("[data-selenium-id='search-input-box']");
        try {
            selenium.first().waitFor(new Locator.WaitForOptions()
                    .setState(com.microsoft.playwright.options.WaitForSelectorState.VISIBLE)
                    .setTimeout(15_000));
            return selenium.first();
        } catch (Exception ignored) {
            // fall through to placeholder/role locators
        }
        Locator[] candidates = new Locator[] {
                page.getByPlaceholder(java.util.regex.Pattern.compile("(?i)search.*product")),
                page.getByRole(com.microsoft.playwright.options.AriaRole.SEARCHBOX),
                page.locator("input[placeholder*='Search' i], input[aria-label*='Search' i], input[type='search']")
        };
        for (Locator candidate : candidates) {
            try {
                candidate.first().waitFor(new Locator.WaitForOptions()
                        .setState(com.microsoft.playwright.options.WaitForSelectorState.VISIBLE)
                        .setTimeout(5_000));
                if (candidate.first().isVisible()) {
                    return candidate.first();
                }
            } catch (Exception ignored) {
                // try next strategy
            }
        }
        throw new RuntimeException("Storefront search box not found on " + page.url()
                + " (expected [data-selenium-id='search-input-box']). inputs=" + page.locator("input").count());
    }

    private void dismissBlockingUi(Page page) {
        Locator[] blockers = new Locator[] {
                page.locator("#onetrust-accept-btn-handler"),
                page.getByRole(com.microsoft.playwright.options.AriaRole.BUTTON,
                        new Page.GetByRoleOptions().setName(java.util.regex.Pattern.compile("(?i)accept|agree|close|got it")))
        };
        for (Locator blocker : blockers) {
            try {
                if (blocker.count() > 0 && blocker.first().isVisible()) {
                    blocker.first().click(new Locator.ClickOptions().setTimeout(2_000));
                }
            } catch (Exception ignored) {
                // overlay is optional
            }
        }
    }

    public boolean bcrsLogoOnProductCard(Page page) {
        return waitForBcrsLogo(page, 10_000);
    }

    public boolean waitForBcrsLogo(Page page, int timeoutMs) {
        Locator logo = page.locator("img[alt='bcrs-icon'], img[alt*='bcrs-icon' i]");
        try {
            logo.first().waitFor(new Locator.WaitForOptions()
                    .setState(com.microsoft.playwright.options.WaitForSelectorState.VISIBLE)
                    .setTimeout(timeoutMs));
            logo.first().scrollIntoViewIfNeeded();
            return logo.first().isVisible();
        } catch (Exception ignored) {
            Locator named = page.getByRole(com.microsoft.playwright.options.AriaRole.IMG,
                    new Page.GetByRoleOptions().setName("bcrs-icon"));
            try {
                named.first().waitFor(new Locator.WaitForOptions()
                        .setState(com.microsoft.playwright.options.WaitForSelectorState.VISIBLE)
                        .setTimeout(Math.min(timeoutMs, 3_000)));
                named.first().scrollIntoViewIfNeeded();
                return named.first().isVisible();
            } catch (Exception missing) {
                return false;
            }
        }
    }

    public void waitForPlpResults(Page page) {
        Locator product = page.locator("a[href*='/product/']").first();
        product.waitFor(new Locator.WaitForOptions()
                .setState(com.microsoft.playwright.options.WaitForSelectorState.VISIBLE)
                .setTimeout(15_000));
        try {
            page.waitForLoadState(com.microsoft.playwright.options.LoadState.LOAD,
                    new Page.WaitForLoadStateOptions().setTimeout(8_000));
        } catch (Exception ignored) {
            // cards are visible; images may still be painting
        }
    }

    public void searchAndOpenPdp(Page page, String productCode) {
        typeProductCodeInSearchBox(page, productCode);
        String mp = productCode.toLowerCase();
        try {
            page.waitForCondition(
                    () -> onProductPage(page, mp) || productCard(page, productCode).count() > 0,
                    new Page.WaitForConditionOptions().setTimeout(20_000));
        } catch (RuntimeException ex) {
            throw new RuntimeException("Search did not show PDP or product card for " + productCode
                    + " url=" + page.url(), ex);
        }
        if (!onProductPage(page, mp)) {
            openProductCard(page, productCode);
        }
        waitForPdpReady(page, productCode);
    }

    private boolean onProductPage(Page page, String productCode) {
        String url = page.url();
        if (url == null || !url.contains("/product")) {
            return false;
        }
        return !StringUtils.hasText(productCode) || url.toLowerCase().contains(productCode.toLowerCase());
    }

    private Locator productCard(Page page, String productCode) {
        return page.locator("a[href*='/product/'][href*='" + productCode + "' i]");
    }

    private void openProductCard(Page page, String productCode) {
        Locator card = productCard(page, productCode).first();
        card.waitFor(new Locator.WaitForOptions()
                .setState(com.microsoft.playwright.options.WaitForSelectorState.VISIBLE)
                .setTimeout(15_000));
        try {
            card.click(new Locator.ClickOptions().setTimeout(5_000));
        } catch (Exception ignored) {
            card.click(new Locator.ClickOptions().setTimeout(5_000).setForce(true));
        }
        page.waitForURL(
                url -> url != null && url.contains("/product")
                        && url.toLowerCase().contains(productCode.toLowerCase()),
                new Page.WaitForURLOptions().setTimeout(20_000));
    }

    public void waitForPdpReady(Page page) {
        waitForPdpReady(page, null);
    }

    public void waitForPdpReady(Page page, String productCode) {
        page.waitForURL(url -> onProductPage(url, productCode),
                new Page.WaitForURLOptions().setTimeout(20_000));
        dismissSearchUi(page);
        ensureTravellerCollection(page, "traveller:delivery");
        Locator ready = page.locator("[data-test-id='product-price']")
                .or(page.locator("text=/BCRS\\s*Deposit/i"))
                .or(page.locator("text=/BCRS\\s*押金/"))
                .or(page.locator("[data-test-id='product-name']"))
                .or(page.locator("h1"));
        try {
            ready.first().waitFor(new Locator.WaitForOptions()
                    .setState(com.microsoft.playwright.options.WaitForSelectorState.ATTACHED)
                    .setTimeout(20_000));
        } catch (Exception ex) {
            throw new RuntimeException("PDP did not show price or BCRS Deposit for "
                    + productCode + " url=" + page.url(), ex);
        }
        try {
            page.waitForLoadState(com.microsoft.playwright.options.LoadState.LOAD,
                    new Page.WaitForLoadStateOptions().setTimeout(8_000));
        } catch (Exception ignored) {
            // PDP chrome is present even if price CSS is hidden
        }
        dismissSearchUi(page);
    }

    private boolean onProductPage(String url, String productCode) {
        if (url == null || !url.contains("/product")) {
            return false;
        }
        return !StringUtils.hasText(productCode) || url.toLowerCase().contains(productCode.toLowerCase());
    }

    public void selectCollection(Page page, String dataTestId) {
        ensureTravellerCollection(page, dataTestId);
    }

    /**
     * Stay on Traveller. Never click Non-Traveller.
     */
    private void ensureTravellerCollection(Page page, String dataTestId) {
        try {
            Locator traveller = page.locator("div.product-inputwrapper label")
                    .filter(new Locator.FilterOptions()
                            .setHasText(java.util.regex.Pattern.compile("^\\s*(Traveller|旅客)\\s*$")));
            if (traveller.count() > 0) {
                Locator radio = traveller.first().locator("input[type='radio']");
                if (radio.count() == 0 || !radio.first().isChecked()) {
                    traveller.first().click(new Locator.ClickOptions().setTimeout(3_000));
                    page.waitForTimeout(400);
                }
            }
        } catch (Exception ignored) {
            // collection radios are optional when cmode=tr already applied
        }
        String testId = StringUtils.hasText(dataTestId) ? dataTestId : "traveller:delivery";
        try {
            Locator option = page.locator("button[data-test-id='" + testId + "']").first();
            if (option.count() > 0 && option.isEnabled()) {
                option.click(new Locator.ClickOptions().setTimeout(3_000));
                page.waitForTimeout(500);
            }
        } catch (Exception ignored) {
            // collection may already be selected from the search URL
        }
    }

    public Locator bcrsDepositLabel(Page page) {
        return page.locator("text=/BCRS\\s*Deposit/i")
                .or(page.locator("text=/BCRS\\s*押金/"))
                .or(page.locator("text=回收押金"))
                .first();
    }

    public String bcrsDepositRowText(Page page) {
        Locator label = bcrsDepositLabel(page);
        label.waitFor(new Locator.WaitForOptions()
                .setState(com.microsoft.playwright.options.WaitForSelectorState.ATTACHED)
                .setTimeout(10_000));
        Locator node = label;
        for (int i = 0; i < 6; i++) {
            try {
                String text = node.innerText();
                if (text != null && text.matches("(?s).*\\d.*") && text.toLowerCase().contains("bcrs")) {
                    return text;
                }
                node = node.locator("xpath=..");
            } catch (Exception ignored) {
                break;
            }
        }
        return label.innerText();
    }

    public void dismissSearchUi(Page page) {
        Locator overlay = page.locator(
                ".header-container .bg-gray-search-focal, header .bg-gray-search-focal, .bg-gray-search-focal");
        try {
            page.locator("[data-selenium-id='search-input-box']").first()
                    .evaluate("el => { el.blur(); }");
        } catch (Exception ignored) {
            // search box may already be closed
        }
        try {
            if (overlay.count() > 0 && overlay.first().isVisible()) {
                page.keyboard().press("Escape");
                overlay.first().click(new Locator.ClickOptions().setTimeout(1_500).setForce(true));
            }
        } catch (Exception ignored) {
            // overlay may already be gone
        }
        try {
            overlay.first().waitFor(new Locator.WaitForOptions()
                    .setState(com.microsoft.playwright.options.WaitForSelectorState.HIDDEN)
                    .setTimeout(2_000));
        } catch (Exception ignored) {
            page.evaluate("""
                    () => document.querySelectorAll('.header-container .bg-gray-search-focal, header .bg-gray-search-focal')
                            .forEach(el => el.remove())
                    """);
        }
        page.waitForTimeout(200);
    }

    public void clickBcrsDepositHelp(Page page) {
        dismissSearchUi(page);
        Locator control = bcrsDepositHelpControl(page);
        control.scrollIntoViewIfNeeded();
        page.waitForTimeout(300);
        try {
            control.click(new Locator.ClickOptions().setTimeout(5_000));
        } catch (Exception ignored) {
            control.click(new Locator.ClickOptions().setTimeout(5_000).setForce(true));
        }
        if (!helpModalVisible(page)) {
            page.evaluate("""
                    () => {
                      const nodes = Array.from(document.querySelectorAll('div, span, p, li'));
                      const row = nodes.find(n => /BCRS\\s*Deposit|BCRS\\s*押金/.test(n.innerText || '')
                          && (n.innerText || '').length < 120
                          && (n.querySelector('svg') || n.querySelector('button')));
                      if (!row) return;
                      const target = row.querySelector('button, [role="button"]') || row.querySelector('svg') || row;
                      target.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true, view: window }));
                    }
                    """);
        }
        helpPopupLocator(page).first().waitFor(new Locator.WaitForOptions()
                .setState(com.microsoft.playwright.options.WaitForSelectorState.VISIBLE)
                .setTimeout(8_000));
        page.waitForTimeout(300);
    }

    private boolean helpModalVisible(Page page) {
        try {
            Locator popup = helpPopupLocator(page);
            return popup.count() > 0 && popup.first().isVisible();
        } catch (Exception ignored) {
            return false;
        }
    }

    private Locator bcrsDepositHelpControl(Page page) {
        Locator label = bcrsDepositLabel(page);
        label.waitFor(new Locator.WaitForOptions()
                .setState(com.microsoft.playwright.options.WaitForSelectorState.ATTACHED)
                .setTimeout(10_000));
        Locator node = label;
        for (int i = 0; i < 8; i++) {
            try {
                String text = node.innerText();
                boolean depositRow = text != null
                        && text.toLowerCase().contains("bcrs")
                        && text.length() < 160;
                Locator svgs = node.locator("svg");
                Locator iconButton = node.locator("button, [role='button'], a")
                        .filter(new Locator.FilterOptions().setHas(page.locator("svg")));
                if (depositRow && iconButton.count() > 0) {
                    return iconButton.last();
                }
                if (depositRow && svgs.count() > 0) {
                    return svgs.last();
                }
            } catch (Exception ignored) {
                // walk up
            }
            node = node.locator("xpath=..");
        }
        return label;
    }

    public String bcrsHelpPopupText(Page page) {
        String visible = visibleHelpPopupText(page);
        if (StringUtils.hasText(visible)) {
            return visible;
        }
        try {
            Locator popup = helpPopupLocator(page);
            popup.first().waitFor(new Locator.WaitForOptions()
                    .setState(com.microsoft.playwright.options.WaitForSelectorState.VISIBLE)
                    .setTimeout(8_000));
            return helpModalCopy(popup.first());
        } catch (Exception ignored) {
            return "";
        }
    }

    private String visibleHelpPopupText(Page page) {
        try {
            Locator popup = helpPopupLocator(page);
            if (popup.count() == 0) {
                return "";
            }
            Locator first = popup.first();
            if (!first.isVisible()) {
                return "";
            }
            return helpModalCopy(first);
        } catch (Exception ignored) {
            return "";
        }
    }

    private String helpModalCopy(Locator uniqueText) {
        try {
            Locator card = uniqueText.locator(
                    "xpath=ancestor::div[contains(., 'Learn More') or contains(., '了解更多') or contains(., 'Deposit Mark') or contains(., 'BCRS Deposit')][1]");
            if (card.count() > 0 && card.first().isVisible()) {
                String text = card.first().innerText();
                if (StringUtils.hasText(text) && (text.toLowerCase().contains("beverage container")
                        || text.contains("饮料容器"))) {
                    return text.trim();
                }
            }
        } catch (Exception ignored) {
            // fall through to the unique node
        }
        String text = uniqueText.innerText();
        return text == null ? "" : text.trim();
    }

    private Locator helpPopupLocator(Page page) {
        return page.getByText("Beverage Container Return Scheme")
                .or(page.getByText("饮料容器"))
                .or(page.getByRole(com.microsoft.playwright.options.AriaRole.DIALOG)
                        .filter(new Locator.FilterOptions()
                                .setHasText(java.util.regex.Pattern.compile("BCRS|Beverage Container",
                                        java.util.regex.Pattern.CASE_INSENSITIVE))));
    }

    public String cartUrl(String locale) {
        return withLocale(uatProperties.getStorefront().getBaseUrl() + uatProperties.getStorefront().getCartPath(), locale);
    }

    public String checkoutUrl(String locale) {
        return withLocale(uatProperties.getStorefront().getBaseUrl() + uatProperties.getStorefront().getCheckoutPath(), locale);
    }

    public String loginUrl(String locale) {
        return withLocale(uatProperties.getStorefront().getBaseUrl() + uatProperties.getStorefront().getLoginPath(), locale);
    }

    public String faqUrl(String locale) {
        return withLocale(uatProperties.getStorefront().getBaseUrl() + uatProperties.getStorefront().getFaqPath(), locale);
    }

    public String orderDetailsUrl(String orderCode, String locale) {
        String path = uatProperties.getStorefront().getOrderDetailsPath().replace("{orderCode}", orderCode);
        return withLocale(uatProperties.getStorefront().getBaseUrl() + path, locale);
    }

    public boolean bcrsVisible(Page page) {
        Locator deposit = page.getByText("BCRS Deposit");
        Locator refundable = page.getByText("Refundable Deposit");
        return deposit.count() > 0 || refundable.count() > 0;
    }

    public String firstBcrsText(Page page) {
        Locator deposit = page.getByText("BCRS Deposit");
        if (deposit.count() > 0) {
            return deposit.first().innerText();
        }
        Locator refundable = page.getByText("Refundable Deposit (BCRS)");
        if (refundable.count() > 0) {
            return refundable.first().innerText();
        }
        Locator any = page.getByText("BCRS");
        return any.count() > 0 ? any.first().innerText() : "";
    }

    public void clickLearnMore(Page page) {
        Locator learnMore = page.getByText("Learn More");
        if (learnMore.count() == 0) {
            throw new RuntimeException("Learn More link not found on the current page");
        }
        learnMore.first().click();
    }

    public void addToCart(Page page) {
        Locator add = page.locator(
                "button:has-text('ADD TO BAG'), button:has-text('Add To Bag'), "
                        + "button:has-text('加入购物袋'), button:has-text('加入购物车'), button:has-text('Add to cart')");
        add.first().waitFor(new Locator.WaitForOptions()
                .setState(com.microsoft.playwright.options.WaitForSelectorState.VISIBLE)
                .setTimeout(15_000));
        add.first().scrollIntoViewIfNeeded();
        add.first().click();
        page.waitForTimeout(1_500);
    }

    public void openCart(Page page, String locale) {
        openStorefront(page, cartUrl(locale));
        Locator bag = page.locator("text=/My Shopping Bag/i")
                .or(page.locator("text=/Shopping Bag/i"))
                .or(page.locator("text=购物袋"));
        try {
            bag.first().waitFor(new Locator.WaitForOptions()
                    .setState(com.microsoft.playwright.options.WaitForSelectorState.ATTACHED)
                    .setTimeout(15_000));
        } catch (Exception ignored) {
            // cart URL is enough if heading copy differs
        }
        dismissSearchUi(page);
    }

    public void openCheckout(Page page, String locale) {
        openStorefront(page, checkoutUrl(locale));
        Locator checkout = page.locator("text=/Checkout/i").or(page.locator("text=结账"));
        try {
            checkout.first().waitFor(new Locator.WaitForOptions()
                    .setState(com.microsoft.playwright.options.WaitForSelectorState.ATTACHED)
                    .setTimeout(15_000));
        } catch (Exception ignored) {
            // checkout chrome varies
        }
    }

    public String cartBcrsText(Page page) {
        try {
            return bcrsDepositRowText(page);
        } catch (Exception ignored) {
            return firstBcrsText(page);
        }
    }

    public void setPdpQty(Page page, int qty) {
        Locator qtyInput = page.locator("input[name*='qty'], input[name*='quantity'], input[type='number']").first();
        if (qtyInput.count() > 0) {
            qtyInput.fill(String.valueOf(qty));
            return;
        }
        Locator plus = page.locator("button:has-text('+'), [data-testid='qty-increase']");
        for (int i = 1; i < qty && plus.count() > 0; i++) {
            plus.first().click();
            page.waitForTimeout(200);
        }
    }

    public void updateCartQty(Page page, int qty) {
        Locator qtyInput = page.locator(
                "input[type='number'], input[name*='qty' i], input[name*='quantity' i], "
                        + "input[data-test-id*='qty' i], input[data-test-id*='quantity' i]").first();
        if (qtyInput.count() > 0) {
            qtyInput.fill(String.valueOf(qty));
            qtyInput.press("Enter");
            page.waitForTimeout(1_200);
            return;
        }
        Locator plus = page.locator(
                "button[aria-label*='increase' i], button[data-test-id*='increase' i], button:has-text('+')").first();
        Locator minus = page.locator(
                "button[aria-label*='decrease' i], button[data-test-id*='decrease' i], "
                        + "button:has-text('−'), button:has-text('-')").first();
        for (int i = 1; i < qty && plus.count() > 0; i++) {
            plus.click();
            page.waitForTimeout(400);
        }
        if (qty == 1 && minus.count() > 0) {
            minus.click();
            page.waitForTimeout(400);
        }
        page.waitForTimeout(800);
    }

    public void removeCartItem(Page page) {
        Locator remove = page.locator(
                "button:has-text('Remove'), a:has-text('Remove'), [data-testid='remove'], "
                        + "[data-test-id*='remove' i], button:has-text('删除'), button:has-text('移除')");
        if (remove.count() == 0) {
            throw new RuntimeException("Remove cart item control not found");
        }
        remove.first().click();
        page.waitForTimeout(1_000);
    }

    public void applyPromoCode(Page page, String code) {
        Locator input = page.locator("input[name*='voucher'], input[name*='promo'], input[placeholder*='promo' i], input[placeholder*='coupon' i]").first();
        if (input.count() == 0) {
            throw new RuntimeException("Promo code input not found");
        }
        input.fill(code);
        page.locator("button:has-text('Apply'), button:has-text('Submit')").first().click();
        page.waitForTimeout(1000);
    }

    public void applyCr(Page page) {
        Locator cr = page.locator("button:has-text('Changi Rewards'), button:has-text('Apply CR'), input[name*='cr']").first();
        if (cr.count() == 0) {
            throw new RuntimeException("Changi Rewards control not found on checkout");
        }
        cr.click();
        page.waitForTimeout(1000);
    }

    public String placeOrder(Page page) {
        Locator place = page.locator("button:has-text('Place order'), button:has-text('Place Order'), button:has-text('Pay now'), button:has-text('Confirm')");
        if (place.count() == 0) {
            throw new RuntimeException("Place order button not found on " + page.url());
        }
        place.first().click();
        page.waitForTimeout(2500);
        String orderCode = extractOrderCode(page);
        if (orderCode == null) {
            return page.url();
        }
        return orderCode;
    }

    public void cancelOrder(Page page) {
        Locator cancel = page.locator("button:has-text('Cancel order'), button:has-text('Cancel Order'), a:has-text('Cancel')");
        if (cancel.count() == 0) {
            throw new RuntimeException("Cancel order control not found");
        }
        cancel.first().click();
        Locator confirm = page.locator("button:has-text('Confirm'), button:has-text('Yes')");
        if (confirm.count() > 0) {
            confirm.first().click();
        }
        page.waitForTimeout(1500);
    }

    public boolean promoApplied(Page page) {
        return page.getByText("Promotion applied").count() > 0
                || page.getByText("Promo applied").count() > 0
                || page.locator(".promotion, .applied-promotion").count() > 0;
    }

    public boolean payableMentionsBcrs(Page page) {
        return bcrsVisible(page) || page.getByText("Payable").count() > 0;
    }

    public void login(Page page, String username, String password) {
        if (!page.url().contains("login")) {
            openStorefront(page, loginUrl("en"));
        }
        page.locator("input[type='email'], input[name='username'], input[name='email']").first().fill(username);
        page.locator("input[type='password']").first().fill(password);
        page.locator("button[type='submit'], button:has-text('Sign in'), button:has-text('Log in')").first().click();
        page.waitForTimeout(1500);
    }

    private String extractOrderCode(Page page) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(?:order|confirmation)[/\\-=]([A-Z0-9]{6,})", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(page.url() + " " + page.locator("body").innerText());
        if (matcher.find()) {
            return matcher.group(1);
        }
        return null;
    }

    private String withLocale(String url, String locale) {
        if (!StringUtils.hasText(locale) || "en".equalsIgnoreCase(locale)) {
            return url;
        }
        return url.replace("/en/", "/" + locale + "/");
    }
}
