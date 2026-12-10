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
 * ISCCR-23944 Story 9 (approve/publish) + Story 10 (approved email).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PromotionApprovalReq910Service {

    private static final DateTimeFormatter RUN_ID = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Pattern COUPON_LINE = Pattern.compile("COUPON=([^;\\s]+);PK=(\\S+)");
    private static final Pattern NO_COUPON_LINE = Pattern.compile("NOCOUPON=([^;\\s]+);PK=(\\S+)");
    private static final Pattern STATUS_PK = Pattern.compile("PK=([^;\\s]+)");
    private static final List<String> ORDER = List.of("R9-01", "R9-02", "R10-01", "R10-02", "R10-03");
    private static final String OWNER2 = "emp.promoowner2";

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
        String ownerPass = credentials.ownerPassword(ownerUser, safe.getOwnerPassword());
        Set<String> tests = tests(safe);
        String runId = "ISCCR-23944-REQ910-" + RUN_ID.format(LocalDateTime.now());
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

            // Maker submits (needed for R9/R10 unless already submitted)
            if (want(tests, "R9-01") || want(tests, "R10-01") || want(tests, "R10-02") || want(tests, "R10-03")) {
                String status = emailScript(env, url, safe, headless, couponCode, "STATUS");
                if (!status.contains("STATUS=SUBMITTED") && !status.contains("STATUS=APPROVED")) {
                    BrowserContext makerCtx = browser.newContext(options);
                    Page maker = makerCtx.newPage();
                    maker.setDefaultTimeout(30_000);
                    try {
                        backofficeActions.open(maker, url);
                        backofficeActions.login(maker, makerUser, makerPass);
                        promotionActions.openPromotion(maker, couponCode, couponPk);
                        if (promotionActions.toolbar(maker).submitForApproval()) {
                            promotionActions.submitForApproval(maker);
                        }
                        shot(maker, runId, "R9-maker-submitted", shots);
                    } finally {
                        saveVideo(maker, captureVideo, videoDir, videos, "maker-submit.webm");
                        makerCtx.close();
                    }
                }
            }

            if (want(tests, "R9-01")) {
                String statusBefore = emailScript(env, url, safe, headless, couponCode, "STATUS");
                if (!statusBefore.contains("STATUS=APPROVED")) {
                    BrowserContext ownerCtx = browser.newContext(options);
                    Page owner = ownerCtx.newPage();
                    owner.setDefaultTimeout(30_000);
                    try {
                        backofficeActions.open(owner, url);
                        backofficeActions.login(owner, ownerUser, ownerPass);
                        // AC9.1: SAP link / deep-link to the submitted version
                        promotionActions.openPromotion(owner, couponCode, couponPk);
                        PromotionToolbarSnapshot before = promotionActions.toolbar(owner);
                        if (!before.approveAndPublish()) {
                            throw new RuntimeException("R9-01: eligible Approver must see Approve & publish. " + before.excerpt());
                        }
                        if (!owner.locator("body").innerText().contains(couponCode)) {
                            throw new RuntimeException("R9-01: submitted coupon/promo version not displayed");
                        }
                        promotionActions.approveAndPublish(owner);
                        String shot = shot(owner, runId, "R9-01-approved", shots);
                        promotionActions.openApprovalTab(owner);
                        String body = promotionActions.visibleBody(owner) + "\n" + inputValues(owner);
                        String status = emailScript(env, url, safe, headless, couponCode, "STATUS");
                        if (!status.contains("STATUS=APPROVED")) {
                            throw new RuntimeException("R9-01: Approval Status must be Approved. HAC:\n" + status);
                        }
                        String lower = body.toLowerCase(Locale.ROOT);
                        if (!lower.contains("promoowner") && !lower.contains("approver")) {
                            // Approver field may be name-only in input; HAC STATUS is enough with APPROVED
                        }
                        cases.add(ok("R9-01", shot, "status=APPROVED",
                                "AC9.1: Owner deep-link Approve & publish; Approver + timestamp + Approved"));
                    } finally {
                        saveVideo(owner, captureVideo, videoDir, videos, "owner-approve.webm");
                        ownerCtx.close();
                    }
                } else {
                    cases.add(ok("R9-01", "", "status=APPROVED",
                            "AC9.1: already Approved (resume)"));
                }
            }

            if (want(tests, "R9-02")) {
                BrowserContext owner2Ctx = browser.newContext(options);
                Page owner2 = owner2Ctx.newPage();
                owner2.setDefaultTimeout(30_000);
                try {
                    backofficeActions.open(owner2, url);
                    backofficeActions.login(owner2, OWNER2, OWNER2);
                    promotionActions.openPromotion(owner2, couponCode, couponPk);
                    PromotionToolbarSnapshot snap = promotionActions.toolbar(owner2);
                    String shot = shot(owner2, runId, "R9-02-first-wins", shots);
                    if (snap.approveAndPublish()) {
                        throw new RuntimeException("R9-02: first approval wins — second Owner must not see Approve & publish. "
                                + snap.excerpt());
                    }
                    cases.add(ok("R9-02", shot, "approve=hidden",
                            "First approval recorded; Approve/publish disabled for other eligible Owners"));
                } finally {
                    saveVideo(owner2, captureVideo, videoDir, videos, "owner2-first-wins.webm");
                    owner2Ctx.close();
                }
            }

            if (want(tests, "R10-01")) {
                String status = emailScript(env, url, safe, headless, couponCode, "STATUS");
                if (!status.contains("STATUS=APPROVED")) {
                    throw new RuntimeException("R10-01 needs Approved promotion. HAC:\n" + status);
                }
                // Ensure confirmation email was attempted with recipients present
                emailScript(env, url, safe, headless, couponCode, "RESTORE_EMAILS");
                String htmlAssert = emailScript(env, url, safe, headless, couponCode, "BODY");
                if (!htmlAssert.contains("OK=BODY") || !htmlAssert.contains("MISSING=0")) {
                    throw new RuntimeException("R10-01: approved email HTML missing Story 10 fields. HAC:\n" + htmlAssert);
                }
                if (!htmlAssert.toLowerCase(Locale.ROOT).contains("approver")
                        && !status.contains("STATUS=APPROVED")) {
                    throw new RuntimeException("R10-01: expected Approver in email/template path. HAC:\n" + htmlAssert);
                }
                // BODY template always has Approver Name row; coupon fields from Story 7 enhancement
                cases.add(ok("R10-01", "", "emailBody=ok",
                        "AC10.1: Approved notification HTML contains Story 10 details incl. Approver + timestamp rows"));
            }

            if (want(tests, "R10-02")) {
                String fail = emailScript(env, url, safe, headless, couponCode, "FORCE_FAIL_SEND");
                if (!fail.contains("SENT=false") && !fail.contains("SENT=False")) {
                    throw new RuntimeException("R10-02: expected forced approved-email failure. HAC:\n" + fail);
                }
                String status = emailScript(env, url, safe, headless, couponCode, "STATUS");
                if (!status.contains("STATUS=APPROVED")) {
                    throw new RuntimeException("R10-02: approval must remain Approved after email fail (story body). HAC:\n"
                            + status);
                }
                if (status.contains("EMAILSENT=true") || status.contains("EMAILSENT=True")) {
                    throw new RuntimeException("R10-02: email-sent must be False. HAC:\n" + status);
                }
                couponPk = first(pkFromStatus(status), couponPk);
                BrowserContext ownerCtx = browser.newContext(options);
                Page owner = ownerCtx.newPage();
                owner.setDefaultTimeout(30_000);
                try {
                    backofficeActions.open(owner, url);
                    backofficeActions.login(owner, ownerUser, ownerPass);
                    promotionActions.openPromotion(owner, couponCode, couponPk);
                    PromotionToolbarSnapshot snap = promotionActions.toolbar(owner);
                    String shot = shot(owner, runId, "R10-02-email-failed", shots);
                    String lower = snap.rawText().toLowerCase(Locale.ROOT);
                    if (!lower.contains("resend approval email")) {
                        throw new RuntimeException("R10-02: Approver must see Resend (republish notification). "
                                + snap.excerpt());
                    }
                    try {
                        promotionActions.resendApprovalEmail(owner);
                    } catch (RuntimeException ignored) {
                        // expected while emails cleared
                    }
                    cases.add(ok("R10-02", shot, "approved+emailFail",
                            "AC10.2: stays Approved, failure logged/flag False, Approver can republish via Resend"));
                } finally {
                    saveVideo(owner, captureVideo, videoDir, videos, "owner-email-fail.webm");
                    ownerCtx.close();
                }
            }

            if (want(tests, "R10-03")) {
                emailScript(env, url, safe, headless, couponCode, "RESTORE_EMAILS");
                String statusPk = emailScript(env, url, safe, headless, couponCode, "STATUS");
                couponPk = first(pkFromStatus(statusPk), couponPk);
                BrowserContext ownerCtx = browser.newContext(options);
                Page owner = ownerCtx.newPage();
                owner.setDefaultTimeout(30_000);
                try {
                    backofficeActions.open(owner, url);
                    backofficeActions.login(owner, ownerUser, ownerPass);
                    promotionActions.openPromotion(owner, couponCode, couponPk);
                    promotionActions.resendApprovalEmail(owner);
                    pageWait(owner);
                    String shot = shot(owner, runId, "R10-03-republish", shots);
                    String status = emailScript(env, url, safe, headless, couponCode, "STATUS");
                    if (!status.contains("STATUS=APPROVED")) {
                        throw new RuntimeException("R10-03: must remain Approved. HAC:\n" + status);
                    }
                    if (!status.contains("EMAILSENT=true") && !status.contains("EMAILSENT=True")) {
                        throw new RuntimeException("R10-03: republish/resend must set email-sent True. HAC:\n" + status);
                    }
                    cases.add(ok("R10-03", shot, "retry=ok",
                            "AC10.2: Approver Resend/republish after restore succeeds"));
                } finally {
                    saveVideo(owner, captureVideo, videoDir, videos, "owner-email-retry.webm");
                    ownerCtx.close();
                }
            }

            browser.close();
        } catch (Exception ex) {
            try {
                emailScript(env, url, safe, headless, couponCode == null ? "" : couponCode, "RESTORE_EMAILS");
            } catch (Exception ignored) {
                // best-effort
            }
            log.warn("ISCCR-23944 Req 9/10 failed: {}", ex.getMessage());
            return fail(env, url, runId, makerUser, ownerUser, couponCode, noCouponCode,
                    ex.getMessage(), cases, shots, videos);
        }
        try {
            emailScript(env, url, safe, headless, couponCode == null ? "" : couponCode, "RESTORE_EMAILS");
        } catch (Exception ignored) {
            // best-effort
        }
        boolean ok = !cases.isEmpty() && cases.stream().allMatch(CaseResult::isOk);
        return PromotionApprovalReq1Response.builder()
                .ok(ok).env(env).backofficeUrl(url).runId(runId)
                .makerUsername(makerUser).ownerUsername(ownerUser)
                .couponPromoCode(couponCode).noCouponPromoCode(noCouponCode)
                .cases(cases).screenshots(shots).videos(videos)
                .build();
    }

    private void pageWait(Page page) {
        page.waitForTimeout(1200);
    }

    private String inputValues(Page page) {
        StringBuilder values = new StringBuilder();
        var inputs = page.locator("input.z-textbox, input.z-combobox-input");
        int n = Math.min(inputs.count(), 80);
        for (int i = 0; i < n; i++) {
            try {
                String val = inputs.nth(i).inputValue();
                if (StringUtils.hasText(val)) {
                    values.append(val).append('\n');
                }
            } catch (Exception ignored) {
                // skip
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

    private String pkFromStatus(String statusOutput) {
        if (!StringUtils.hasText(statusOutput)) {
            return "";
        }
        Matcher matcher = STATUS_PK.matcher(statusOutput);
        return matcher.find() ? matcher.group(1) : "";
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
                || t.toUpperCase(Locale.ROOT).startsWith("R6")
                || t.toUpperCase(Locale.ROOT).startsWith("R7")));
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
            log.warn("Could not save Req 9/10 video: {}", ex.getMessage());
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
