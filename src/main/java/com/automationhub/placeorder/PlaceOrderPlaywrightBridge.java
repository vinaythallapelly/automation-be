package com.automationhub.placeorder;

import com.automationhub.playwright.browser.BrowserFactory;
import com.automationhub.playwright.util.ScreenshotUtil;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.options.WaitForSelectorState;
import com.microsoft.playwright.options.WaitUntilState;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Component
@RequiredArgsConstructor
public class PlaceOrderPlaywrightBridge {

    private static final Pattern CODE = Pattern.compile("[?&]code=([^&]+)");
    private static final Pattern PAYMENT = Pattern.compile("paymentResponse=([^&]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern INVOICE = Pattern.compile("invoiceNo['\"\\s:=]+['\"]?(\\d{10,})");
    private static final int HOSTED_MS = 90_000;
    private static final int CIAM_MS = 45_000;
    private static final String ATOME_MOBILE = "80000239";
    private static final String ATOME_OTP = "4108";

    private final BrowserFactory browserFactory;
    private final ScreenshotUtil screenshotUtil;
    private final ConcurrentHashMap<String, List<SessionBrowser>> live = new ConcurrentHashMap<>();

    public SessionBrowser open(String jobId, int sessionIndex, boolean headless, int slowMo) {
        Path harDir = Paths.get("artifacts", "har", jobId);
        try {
            Files.createDirectories(harDir);
        } catch (Exception ignored) {
            // evidence dirs are best-effort
        }
        Playwright playwright = browserFactory.createPlaywright();
        Browser browser = browserFactory.launchBrowser(playwright, headless, slowMo);
        BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                .setIgnoreHTTPSErrors(true)
                .setViewportSize(1400, 900)
                .setRecordHarPath(harDir.resolve("session-" + sessionIndex + ".har")));
        Page page = context.newPage();
        SessionBrowser session = new SessionBrowser(playwright, browser, context, page, jobId, sessionIndex);
        live.computeIfAbsent(jobId, key -> new CopyOnWriteArrayList<>()).add(session);
        return session;
    }

    public void abort(String jobId) {
        if (!StringUtils.hasText(jobId)) {
            return;
        }
        List<SessionBrowser> browsers = live.remove(jobId.trim());
        if (browsers == null) {
            return;
        }
        for (SessionBrowser browser : browsers) {
            try {
                browser.close();
            } catch (Exception ignored) {
                // Stop must not wait on Playwright
            }
        }
    }

    public String loginCiam(SessionBrowser browser, String loginUrl, String email, String password,
                            PlaceOrderModels.SessionStatus session) {
        Page page = browser.page;
        page.setDefaultTimeout(CIAM_MS);
        final String[] captured = { "" };
        java.util.function.Predicate<String> hubCodeRedirect = url ->
                StringUtils.hasText(codeFrom(url))
                        && url.contains("/login")
                        && (url.contains("ishopchangi.com") || url.contains("localhost") || url.contains("127.0.0.1"));
        page.context().onRequest(request -> {
            String code = codeFrom(request.url());
            if (StringUtils.hasText(code) && hubCodeRedirect.test(request.url())) {
                captured[0] = code;
            }
        });
        page.route(hubCodeRedirect, route -> {
            captured[0] = codeFrom(route.request().url());
            route.fulfill(new Route.FulfillOptions()
                    .setStatus(200)
                    .setContentType("text/html; charset=utf-8")
                    .setBody("<html><body>ciam-code-captured</body></html>"));
        });
        try {
            page.navigate(loginUrl, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED).setTimeout(CIAM_MS));
            shot(browser, session, "ciam-open");
            if (StringUtils.hasText(captured[0])) {
                return captured[0];
            }
            String already = codeFrom(page.url());
            if (StringUtils.hasText(already)) {
                return already;
            }
            Locator emailField = page.getByLabel("Email address");
            emailField.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE).setTimeout(CIAM_MS));
            emailField.fill(email == null ? "" : email);
            shot(browser, session, "ciam-email");
            Locator passwordField = page.getByLabel("Password*");
            passwordField.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE).setTimeout(CIAM_MS));
            passwordField.fill(password == null ? "" : password);
            shot(browser, session, "ciam-password");
            page.locator("input[type='submit'][value='Login']").click();
            shot(browser, session, "ciam-after-submit");
            page.waitForCondition(
                    () -> StringUtils.hasText(captured[0]) || StringUtils.hasText(codeFrom(page.url())),
                    new Page.WaitForConditionOptions().setTimeout(CIAM_MS));
            shot(browser, session, "ciam-redirect");
            String code = StringUtils.hasText(captured[0]) ? captured[0] : codeFrom(page.url());
            if (!StringUtils.hasText(code)) {
                throw new IllegalStateException("CIAM login did not return ?code= on " + page.url());
            }
            page.unroute(hubCodeRedirect);
            browser.freshPage();
            return code;
        } catch (RuntimeException ex) {
            shot(browser, session, "ciam-failed");
            if (closed(ex) || browser.page.isClosed()) {
                throw new IllegalStateException("CIAM Chromium window closed for " + email
                        + ". Do not close headed browsers. Two headed sessions can crash Chromium — retry headless, or one user at a time.", ex);
            }
            throw new IllegalStateException("CIAM login failed for " + email + " on " + page.url() + ": " + ex.getMessage(), ex);
        } finally {
            try {
                page.unroute(hubCodeRedirect);
            } catch (Exception ignored) {
                // payment routes must not stay intercepted
            }
        }
    }

    public Map<String, String> encryptCard(SessionBrowser browser, String hubOrigin, String pan,
                                           PlaceOrderModels.SessionStatus session) {
        if (!StringUtils.hasText(hubOrigin)) {
            throw new IllegalStateException("hubOrigin is required to load My2c2p SDK");
        }
        String origin = hubOrigin.replaceAll("/$", "");
        String html = """
                <html><body>
                <form id="2c2p-payment-form">
                  <input id="cardNumber" data-encrypt="cardnumber" value="%s" />
                  <input data-encrypt="month" value="12" />
                  <input data-encrypt="year" value="2030" />
                  <input id="cardCvv" data-encrypt="cvv" value="123" />
                </form>
                <script src="%s/vendor/pgw-securepay-sdk-2.0.0.min.js"></script>
                </body></html>
                """.formatted(pan, origin);
        browser.page.setContent(html, new Page.SetContentOptions().setWaitUntil(WaitUntilState.LOAD));
        browser.page.waitForFunction("() => window.My2c2p && typeof window.My2c2p.getEncrypted === 'function'");
        shot(browser, session, "my2c2p-encrypt");
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) browser.page.evaluate("""
                () => new Promise((resolve, reject) => {
                  window.My2c2p.getEncrypted('2c2p-payment-form', (payload, errCode, errDesc) => {
                    if (errCode !== 0 || !payload || !payload.encryptedCardInfo) {
                      reject(errDesc || ('encrypt failed ' + errCode));
                      return;
                    }
                    resolve(payload);
                  });
                })
                """);
        Map<String, String> out = new LinkedHashMap<>();
        out.put("encryptedValue", String.valueOf(data.get("encryptedCardInfo")));
        out.put("maskedCardNumber", String.valueOf(data.getOrDefault("maskedCardInfo", "")));
        out.put("expMonthCardInfo", String.valueOf(data.getOrDefault("expMonthCardInfo", "12")));
        out.put("expYearCardInfo", String.valueOf(data.getOrDefault("expYearCardInfo", "2030")));
        return out;
    }

    public String completeHostedPayment(SessionBrowser browser, String paymentUrl,
                                       PlaceOrderModels.SessionStatus session, String paymentType, String hubOrigin) {
        if (!StringUtils.hasText(paymentType) || "ATOME".equalsIgnoreCase(paymentType)) {
            log.info("Atome hosted payment hubOrigin={}", hubOrigin);
            return completeAtomePayment(browser, paymentUrl, session);
        }
        Page page = browser.page;
        page.setDefaultTimeout(HOSTED_MS);
        Response response = page.navigate(paymentUrl, new Page.NavigateOptions()
                .setWaitUntil(WaitUntilState.DOMCONTENTLOADED)
                .setTimeout(HOSTED_MS));
        shot(browser, session, "hosted-open");
        clickIfPresent(page, "button:has-text('Pay now'), button:has-text('Confirm'), button:has-text('Submit'), button:has-text('Continue'), input[type='submit']");
        fillFirstOptional(page, "input[name*='otp' i], input[id*='otp' i], input[autocomplete='one-time-code']", "123456");
        clickIfPresent(page, "button:has-text('Pay now'), button:has-text('Submit'), button:has-text('Confirm')");
        page.waitForTimeout(1_200);
        shot(browser, session, "hosted-after-click");
        try {
            page.waitForURL(url -> url.contains("paymentResponse") || url.contains("paid=1") || url.contains("/orders")
                            || url.contains("payment-callback") || url.contains("invoiceNo"),
                    new Page.WaitForURLOptions().setTimeout(HOSTED_MS));
        } catch (Exception ignored) {
            // still try current URL / body
        }
        clickDevsfIfPresent(page);
        shot(browser, session, "hosted-return");
        String result = requirePaymentResult(page, response == null ? "" : response.url());
        if (!StringUtils.hasText(result)) {
            throw new IllegalStateException("Hosted payment did not return paymentResponse. Last URL=" + page.url());
        }
        return result;
    }

    /**
     * Atome sandbox selectors from live UAT pages.
     * Pay in Browser tab → mobile 80000239 → OTP 4108 → Next → Confirm
     * → Back to merchant → Redirect to devsf (https://dev.ishopchangi.com/orders).
     */
    private String completeAtomePayment(SessionBrowser browser, String paymentUrl, PlaceOrderModels.SessionStatus session) {
        Page page = browser.page;
        if (page.isClosed()) {
            throw new IllegalStateException("Atome: Chromium page already closed. Do not close headed browsers.");
        }
        page.setDefaultTimeout(HOSTED_MS);
        page.navigate(paymentUrl, new Page.NavigateOptions()
                .setWaitUntil(WaitUntilState.DOMCONTENTLOADED)
                .setTimeout(HOSTED_MS));
        shot(browser, session, "atome-open");

        clickWait(page, "div.tab:has-text('Pay in Browser'), div.tab.active:has(p:has-text('Pay in Browser'))");
        page.waitForTimeout(600);
        shot(browser, session, "atome-browser");

        fillAtomeField(page, "input[name='mobile'][placeholder='Input phone number'], input[name='mobile']", ATOME_MOBILE);
        fillAtomeField(page, "input[name='otp'][placeholder='Input OTP'], input[name='otp']", ATOME_OTP);
        clickWait(page, "button.login__form__save:has-text('Next'), button[type='submit']:has-text('Next')");
        page.waitForTimeout(800);
        shot(browser, session, "atome-next");

        clickWait(page, "div.confirm-order-btn:has-text('Confirm'), div.confirm-order-btn");
        page.waitForTimeout(800);
        shot(browser, session, "atome-confirm");

        clickWait(page, "div.back-btn:has-text('Back to merchant'), div.back-btn");
        try {
            page.waitForURL(url -> url.contains("payment-callback") || url.contains("execute-api")
                            || url.contains("dev.ishopchangi.com") || url.contains("invoiceNo")
                            || url.contains("paymentResponse"),
                    new Page.WaitForURLOptions().setTimeout(HOSTED_MS));
        } catch (Exception ignored) {
            page.waitForTimeout(2_000);
        }
        shot(browser, session, "atome-relay");
        String invoice = invoiceFrom(page);

        clickWait(page, "button.route-btn[data-url='https://dev.ishopchangi.com/orders'], button.route-btn:has-text('Redirect to devsf')");
        try {
            page.waitForURL(url -> url.contains("dev.ishopchangi.com") || url.contains("/orders") || url.contains("paid=1")
                            || url.contains("paymentResponse"),
                    new Page.WaitForURLOptions().setTimeout(HOSTED_MS));
        } catch (Exception ignored) {
            page.waitForTimeout(1_200);
        }
        shot(browser, session, "atome-devsf");

        String result = requirePaymentResult(page, page.url());
        if (StringUtils.hasText(result)) {
            return result;
        }
        if (StringUtils.hasText(invoice)) {
            return "{\"invoiceNo\":\"" + invoice + "\"}";
        }
        throw new IllegalStateException("Atome finished but no invoiceNo / paymentResponse. Last URL=" + page.url());
    }

    private void fillAtomeField(Page page, String selector, String value) {
        Locator locator = page.locator(selector);
        locator.first().waitFor(new Locator.WaitForOptions().setTimeout(HOSTED_MS));
        locator.first().fill(value == null ? "" : value);
    }

    private void clickWait(Page page, String selector) {
        Locator locator = page.locator(selector).first();
        locator.waitFor(new Locator.WaitForOptions().setTimeout(HOSTED_MS));
        locator.click();
    }

    private void clickDevsfIfPresent(Page page) {
        Locator devsf = page.locator("button.route-btn[data-url='https://dev.ishopchangi.com/orders'], button.route-btn:has-text('Redirect to devsf')");
        if (devsf.count() == 0) {
            return;
        }
        devsf.first().click();
    }

    private String invoiceFrom(Page page) {
        String blob = page.url() + " " + safeContent(page);
        Matcher matcher = INVOICE.matcher(blob);
        return matcher.find() ? matcher.group(1) : "";
    }

    private String safeContent(Page page) {
        try {
            return page.content();
        } catch (Exception ignored) {
            return page.locator("body").innerText();
        }
    }

    private String requirePaymentResult(Page page, String extraUrl) {
        String extracted = extractPaymentResponse(page.url());
        if (!StringUtils.hasText(extracted)) {
            extracted = extractPaymentResponse(safeContent(page));
        }
        if (!StringUtils.hasText(extracted)) {
            extracted = extractPaymentResponse(extraUrl);
        }
        if (StringUtils.hasText(extracted)) {
            return extracted;
        }
        String invoice = invoiceFrom(page);
        return StringUtils.hasText(invoice) ? "{\"invoiceNo\":\"" + invoice + "\"}" : "";
    }

    public void shot(SessionBrowser browser, PlaceOrderModels.SessionStatus session, String label) {
        String path = screenshotUtil.captureNamed(
                browser.page,
                browser.jobId,
                "s" + browser.sessionIndex + "-" + label,
                false);
        if (StringUtils.hasText(path)) {
            session.getScreenshots().add(path);
        }
    }

    private String codeFrom(String href) {
        if (!StringUtils.hasText(href)) {
            return "";
        }
        Matcher matcher = CODE.matcher(href);
        if (!matcher.find()) {
            return "";
        }
        return java.net.URLDecoder.decode(matcher.group(1), java.nio.charset.StandardCharsets.UTF_8);
    }

    private void fillFirstOptional(Page page, String selector, String value) {
        Locator locator = page.locator(selector);
        if (locator.count() > 0) {
            locator.first().fill(value == null ? "" : value);
        }
    }

    private void clickIfPresent(Page page, String selector) {
        Locator locator = page.locator(selector);
        if (locator.count() > 0) {
            locator.first().click();
        }
    }

    private String extractPaymentResponse(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "";
        }
        Matcher matcher = PAYMENT.matcher(raw);
        if (matcher.find()) {
            return java.net.URLDecoder.decode(matcher.group(1), java.nio.charset.StandardCharsets.UTF_8);
        }
        return "";
    }

    private boolean closed(Throwable error) {
        String text = error == null ? "" : String.valueOf(error.getMessage());
        return text.contains("TargetClosed") || text.contains("has been closed") || text.contains("Browser has been closed");
    }

    public static final class SessionBrowser implements AutoCloseable {
        private final Playwright playwright;
        private final Browser browser;
        private final BrowserContext context;
        Page page;
        final String jobId;
        final int sessionIndex;

        SessionBrowser(Playwright playwright, Browser browser, BrowserContext context, Page page, String jobId, int sessionIndex) {
            this.playwright = playwright;
            this.browser = browser;
            this.context = context;
            this.page = page;
            this.jobId = jobId;
            this.sessionIndex = sessionIndex;
        }

        void freshPage() {
            Page next = context.newPage();
            try {
                if (page != null && !page.isClosed()) {
                    page.close();
                }
            } catch (Exception ignored) {
                // payment uses a clean tab
            }
            this.page = next;
        }

        @Override
        public void close() {
            try {
                context.close();
            } catch (Exception ignored) {
                // ignore
            }
            try {
                browser.close();
            } catch (Exception ignored) {
                // ignore
            }
            try {
                playwright.close();
            } catch (Exception ignored) {
                // ignore
            }
        }
    }
}
