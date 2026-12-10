package com.automationhub.service;

import com.automationhub.config.UatCredentialResolver;
import com.automationhub.config.UatProperties;
import com.automationhub.dto.PromotionApprovalReq1Request;
import com.automationhub.dto.PromotionApprovalReq1Response;
import com.automationhub.dto.PromotionApprovalReq1Response.CaseResult;
import com.automationhub.playwright.actions.BackofficeActions;
import com.automationhub.playwright.actions.PromotionApprovalActions;
import com.automationhub.playwright.actions.PromotionToolbarSnapshot;
import com.automationhub.playwright.browser.BrowserFactory;
import com.automationhub.playwright.util.ScreenshotUtil;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Video;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ISCCR-23944 Story 7 — approval notification email (AC7.1 success + AC7.2 fail/retry).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PromotionApprovalReq7Service {

    private static final DateTimeFormatter RUN_ID = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Pattern COUPON_LINE = Pattern.compile("COUPON=([^;\\s]+);PK=(\\S+)");
    private static final Pattern NO_COUPON_LINE = Pattern.compile("NOCOUPON=([^;\\s]+);PK=(\\S+)");
    private static final List<String> ORDER = List.of("R7-01", "R7-02", "R7-03");

    private final PromotionApprovalReq1Service req1Service;
    private final UatProperties uatProperties;
    private final UatCredentialResolver credentials;
    private final BackofficeActions backofficeActions;
    private final PromotionApprovalActions promotionActions;
    private final BrowserFactory browserFactory;
    private final ScreenshotUtil screenshotUtil;
    private final HacGroovyRunner hacGroovyRunner;

    public PromotionApprovalReq1Response run(PromotionApprovalReq1Request request) {
        PromotionApprovalReq1Request safe = request == null ? new PromotionApprovalReq1Request() : request;
        String env = StringUtils.hasText(safe.getEnv()) ? safe.getEnv().trim().toLowerCase(Locale.ROOT) : "local";
        String url = req1Service.resolveBackofficeUrl(env, safe.getBackofficeUrl());
        String makerUser = credentials.makerUser(safe.getMakerUsername());
        String makerPass = credentials.makerPassword(makerUser, safe.getMakerPassword());
        String ownerUser = credentials.ownerUser(safe.getOwnerUsername());
        Set<String> tests = tests(safe);
        String runId = "ISCCR-23944-REQ7-" + RUN_ID.format(LocalDateTime.now());
        List<CaseResult> cases = new ArrayList<>();
        List<String> shots = new ArrayList<>();
        List<String> videos = new ArrayList<>();
        String couponCode = safe.getCouponPromoCode();
        String noCouponCode = safe.getNoCouponPromoCode();
        String couponPk = null;
        boolean headless = safe.isHeadless() || uatProperties.isPlaywrightHeadless();
        boolean captureVideo = safe.isCaptureVideo();
        Path videoDir = Paths.get("artifacts/videos/" + runId);
        try {
            if (safe.isSeedViaHac() && !StringUtils.hasText(couponCode)) {
                SeededPromos seeded = seedViaHac(env, url, safe, headless);
                couponCode = seeded.couponCode;
                couponPk = seeded.couponPk;
                noCouponCode = first(noCouponCode, seeded.noCouponCode);
            }
            // Ensure Maker/Owner have emails before success path
            emailScript(env, url, safe, headless, couponCode, "RESTORE_EMAILS");
        } catch (Exception ex) {
            return fail(env, url, runId, makerUser, ownerUser, couponCode, noCouponCode,
                    "Admin HAC seed/restore failed: " + ex.getMessage(), cases, shots, videos);
        }
        try (Playwright playwright = browserFactory.createPlaywright()) {
            Browser browser = browserFactory.launchBrowser(playwright, headless, uatProperties.getPlaywrightSlowMo());
            Browser.NewContextOptions options = new Browser.NewContextOptions()
                    .setIgnoreHTTPSErrors(true)
                    .setViewportSize(1440, 1000);
            if (captureVideo) {
                Files.createDirectories(videoDir);
                options.setRecordVideoDir(videoDir).setRecordVideoSize(1440, 1000);
            }
            BrowserContext ctx = browser.newContext(options);
            Page page = ctx.newPage();
            page.setDefaultTimeout(30_000);
            try {
                backofficeActions.open(page, url);
                backofficeActions.login(page, makerUser, makerPass);
                promotionActions.openPromotion(page, couponCode, couponPk);

                if (want(tests, "R7-01")) {
                    if (promotionActions.toolbar(page).submitForApproval()) {
                        promotionActions.submitForApproval(page);
                    }
                    promotionActions.openApprovalTab(page);
                    String body = promotionActions.visibleBody(page);
                    String inputs = inputValues(page);
                    String hay = (body + "\n" + inputs).toLowerCase(Locale.ROOT);
                    String shot = shot(page, runId, "R7-01-email-sent", shots);
                    if (!hay.contains("submitted")) {
                        throw new RuntimeException("R7-01: expected Submitted for Approval. " + excerpt(body));
                    }
                    boolean sentFlag = hay.contains("true") && (hay.contains("email sent") || hay.contains("approvalemailsent")
                            || inputs.toLowerCase(Locale.ROOT).contains("true"));
                    // Prefer HAC authoritative flag + HTML body labels
                    String status = emailScript(env, url, safe, headless, couponCode, "STATUS");
                    String htmlAssert = emailScript(env, url, safe, headless, couponCode, "BODY");
                    if (!status.contains("STATUS=SUBMITTED")) {
                        throw new RuntimeException("R7-01: approval must stay SUBMITTED. HAC:\n" + status);
                    }
                    if (!status.contains("EMAILSENT=true") && !status.contains("EMAILSENT=True")) {
                        throw new RuntimeException("R7-01: Promo approval email sent must be True. HAC:\n" + status
                                + "\nUI:\n" + excerpt(body + " " + inputs));
                    }
                    if (!htmlAssert.contains("OK=BODY") || !htmlAssert.contains("MISSING=0")) {
                        throw new RuntimeException("R7-01: email HTML missing required Story 7 fields. HAC:\n" + htmlAssert);
                    }
                    if (!sentFlag && !status.contains("EMAILSENT=true")) {
                        throw new RuntimeException("R7-01: UI does not show email-sent True. " + excerpt(body));
                    }
                    cases.add(ok("R7-01", shot, "emailSent=true",
                            "AC7.1: Submitted + email sent flag/timestamp; HTML has all Story 7 fields"));
                }

                if (want(tests, "R7-02")) {
                    String fail = emailScript(env, url, safe, headless, couponCode, "FORCE_FAIL_SEND");
                    if (!fail.contains("SENT=false") && !fail.contains("SENT=False")) {
                        throw new RuntimeException("R7-02: expected forced email send failure. HAC:\n" + fail);
                    }
                    // Re-open editor to see Resend + flag
                    promotionActions.openPromotion(page, couponCode, couponPk);
                    PromotionToolbarSnapshot toolbar = promotionActions.toolbar(page);
                    String shot = shot(page, runId, "R7-02-email-failed", shots);
                    String status = emailScript(env, url, safe, headless, couponCode, "STATUS");
                    if (!status.contains("STATUS=SUBMITTED")) {
                        throw new RuntimeException("R7-02: approval must remain pending (SUBMITTED). HAC:\n" + status);
                    }
                    if (status.contains("EMAILSENT=true") || status.contains("EMAILSENT=True")) {
                        throw new RuntimeException("R7-02: email-sent flag must be False after failure. HAC:\n" + status);
                    }
                    String lower = toolbar.rawText().toLowerCase(Locale.ROOT);
                    if (!lower.contains("resend approval email")) {
                        throw new RuntimeException("R7-02: Maker must see Resend approval email. " + toolbar.excerpt());
                    }
                    // Attempt Resend while emails cleared — expect failure notification / still false
                    try {
                        promotionActions.resendApprovalEmail(page);
                    } catch (RuntimeException ignored) {
                        // dialog/error path is acceptable
                    }
                    page.waitForTimeout(1000);
                    String afterResend = emailScript(env, url, safe, headless, couponCode, "STATUS");
                    if (!afterResend.contains("STATUS=SUBMITTED")) {
                        throw new RuntimeException("R7-02: still SUBMITTED after failed resend. HAC:\n" + afterResend);
                    }
                    cases.add(ok("R7-02", shot, "emailSent=false",
                            "AC7.2: delivery fail — stays Submitted, flag False, Resend available"));
                }

                if (want(tests, "R7-03")) {
                    emailScript(env, url, safe, headless, couponCode, "RESTORE_EMAILS");
                    promotionActions.openPromotion(page, couponCode, couponPk);
                    promotionActions.resendApprovalEmail(page);
                    page.waitForTimeout(1200);
                    String shot = shot(page, runId, "R7-03-email-retry", shots);
                    String status = emailScript(env, url, safe, headless, couponCode, "STATUS");
                    if (!status.contains("STATUS=SUBMITTED")) {
                        throw new RuntimeException("R7-03: approval must remain SUBMITTED after retry. HAC:\n" + status);
                    }
                    if (!status.contains("EMAILSENT=true") && !status.contains("EMAILSENT=True")) {
                        throw new RuntimeException("R7-03: Resend must set email-sent True. HAC:\n" + status);
                    }
                    cases.add(ok("R7-03", shot, "retry=ok",
                            "AC7.2: Maker Resend after restore succeeds; email-sent True"));
                }
            } finally {
                try {
                    emailScript(env, url, safe, headless, couponCode == null ? "" : couponCode, "RESTORE_EMAILS");
                } catch (Exception ignored) {
                    // best-effort restore
                }
                saveVideo(page, captureVideo, videoDir, videos, "maker-req7.webm");
                ctx.close();
            }
            browser.close();
        } catch (Exception ex) {
            try {
                emailScript(env, url, safe, headless, couponCode == null ? "" : couponCode, "RESTORE_EMAILS");
            } catch (Exception ignored) {
                // best-effort
            }
            log.warn("ISCCR-23944 Req 7 failed: {}", ex.getMessage());
            return fail(env, url, runId, makerUser, ownerUser, couponCode, noCouponCode,
                    ex.getMessage(), cases, shots, videos);
        }
        boolean ok = !cases.isEmpty() && cases.stream().allMatch(CaseResult::isOk);
        return PromotionApprovalReq1Response.builder()
                .ok(ok).env(env).backofficeUrl(url).runId(runId)
                .makerUsername(makerUser).ownerUsername(ownerUser)
                .couponPromoCode(couponCode).noCouponPromoCode(noCouponCode)
                .cases(cases).screenshots(shots).videos(videos)
                .build();
    }

    private String inputValues(Page page) {
        StringBuilder values = new StringBuilder();
        var inputs = page.locator("input.z-textbox, input.z-combobox-input, .z-radio-on, .z-radio");
        int n = Math.min(inputs.count(), 100);
        for (int i = 0; i < n; i++) {
            try {
                String val = inputs.nth(i).inputValue();
                if (StringUtils.hasText(val)) {
                    values.append(val).append('\n');
                }
            } catch (Exception ignored) {
                // radio / non-input
            }
        }
        return values.toString();
    }

    private String emailScript(String env, String backofficeUrl, PromotionApprovalReq1Request request,
                               boolean headless, String code, String mode) {
        String template;
        try {
            template = new String(new ClassPathResource("hac/assert-promo-approval-email.groovy").getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new RuntimeException("Could not load assert-promo-approval-email.groovy", ex);
        }
        String script = template.replace("__CODE__", code == null ? "" : code).replace("__MODE__", mode);
        String hacUrl = PromotionApprovalReq1Service.looksLikeLocalHybris(backofficeUrl)
                ? trimSlash(backofficeUrl).replace("/backoffice", "")
                : hacGroovyRunner.resolveHacUrl(env, null);
        String user = StringUtils.hasText(request.getHacUsername()) ? request.getHacUsername() : "admin";
        String password = StringUtils.hasText(request.getHacPassword()) ? request.getHacPassword() : "nimda";
        boolean commit = !"BODY".equalsIgnoreCase(mode) && !"STATUS".equalsIgnoreCase(mode);
        String output = hacGroovyRunner.execute(HacGroovyRunner.Run.builder()
                .env(env)
                .hacUrl(hacUrl)
                .username(user)
                .password(password)
                .script(script)
                .commit(commit)
                .headless(headless)
                .timeoutSeconds(90)
                .build());
        if (output == null || !output.contains("OK=")) {
            throw new RuntimeException("HAC email script " + mode + " failed:\n" + output);
        }
        return output;
    }

    private SeededPromos seedViaHac(String env, String backofficeUrl, PromotionApprovalReq1Request request, boolean headless) {
        String hacUrl = PromotionApprovalReq1Service.looksLikeLocalHybris(backofficeUrl)
                ? trimSlash(backofficeUrl).replace("/backoffice", "")
                : hacGroovyRunner.resolveHacUrl(env, null);
        String user = StringUtils.hasText(request.getHacUsername()) ? request.getHacUsername() : "admin";
        String password = StringUtils.hasText(request.getHacPassword()) ? request.getHacPassword() : "nimda";
        String script;
        try {
            script = new String(new ClassPathResource("hac/seed-promo-approval-req1.groovy").getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new RuntimeException("Could not load HAC seed script", ex);
        }
        String output = hacGroovyRunner.execute(HacGroovyRunner.Run.builder()
                .env(env)
                .hacUrl(hacUrl)
                .username(user)
                .password(password)
                .script(script)
                .commit(true)
                .headless(headless)
                .timeoutSeconds(90)
                .build());
        Matcher coupon = COUPON_LINE.matcher(output == null ? "" : output);
        Matcher plain = NO_COUPON_LINE.matcher(output == null ? "" : output);
        if (!coupon.find() || !plain.find()) {
            throw new RuntimeException("HAC seed did not print COUPON/NOCOUPON lines. Output:\n" + output);
        }
        return new SeededPromos(coupon.group(1), coupon.group(2), plain.group(1), plain.group(2));
    }

    private boolean want(Set<String> tests, String id) {
        return tests.contains(id);
    }

    private Set<String> tests(PromotionApprovalReq1Request request) {
        LinkedHashSet<String> selected = new LinkedHashSet<>();
        List<String> raw = request.getTests();
        boolean otherDefaults = raw != null && raw.stream().allMatch(t -> t != null
                && (t.toUpperCase(Locale.ROOT).matches("T[124]")
                || t.toUpperCase(Locale.ROOT).startsWith("R2")
                || t.toUpperCase(Locale.ROOT).startsWith("R4")
                || t.toUpperCase(Locale.ROOT).startsWith("R5")
                || t.toUpperCase(Locale.ROOT).startsWith("R6")));
        if (raw == null || raw.isEmpty() || otherDefaults) {
            selected.addAll(ORDER);
        } else {
            for (String item : raw) {
                if (StringUtils.hasText(item)) {
                    selected.add(item.trim().toUpperCase(Locale.ROOT));
                }
            }
        }
        if (StringUtils.hasText(request.getResumeFrom())) {
            String resume = request.getResumeFrom().trim().toUpperCase(Locale.ROOT);
            int start = ORDER.indexOf(resume);
            if (start >= 0) {
                selected.removeIf(id -> ORDER.indexOf(id) >= 0 && ORDER.indexOf(id) < start);
            }
        }
        return selected;
    }

    private String shot(Page page, String runId, String name, List<String> shots) {
        String path = screenshotUtil.captureNamed(page, runId, name, false);
        shots.add(path);
        return path;
    }

    private void saveVideo(Page page, boolean captureVideo, Path videoDir, List<String> videos, String fileName) {
        if (!captureVideo || page == null) {
            return;
        }
        try {
            Video video = page.video();
            if (!page.isClosed()) {
                page.close();
            }
            if (video == null) {
                return;
            }
            Path dest = videoDir.resolve(fileName);
            Files.createDirectories(videoDir);
            video.saveAs(dest);
            videos.add(dest.toString().replace('\\', '/'));
        } catch (Exception ex) {
            log.warn("Could not save Req 7 video: {}", ex.getMessage());
        }
    }

    private CaseResult ok(String id, String shot, String summary, String detail) {
        return CaseResult.builder().id(id).ok(true).summary(summary).detail(detail).screenshot(shot).build();
    }

    private PromotionApprovalReq1Response fail(String env, String url, String runId, String maker, String owner,
                                               String coupon, String plain, String error,
                                               List<CaseResult> cases, List<String> shots, List<String> videos) {
        return PromotionApprovalReq1Response.builder()
                .ok(false).env(env).backofficeUrl(url).runId(runId)
                .makerUsername(maker).ownerUsername(owner)
                .couponPromoCode(coupon).noCouponPromoCode(plain)
                .error(error).cases(cases).screenshots(shots).videos(videos)
                .build();
    }

    private String excerpt(String body) {
        String text = body == null ? "" : body.replaceAll("\\s+", " ").trim();
        return text.substring(0, Math.min(text.length(), 800));
    }

    private String first(String... values) {
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return value;
            }
        }
        return "";
    }

    private String trimSlash(String url) {
        if (!StringUtils.hasText(url)) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private record SeededPromos(String couponCode, String couponPk, String noCouponCode, String noCouponPk) {
    }
}
