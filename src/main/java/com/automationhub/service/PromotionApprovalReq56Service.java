package com.automationhub.service;

import com.automationhub.config.UatCredentialResolver;
import com.automationhub.config.UatProperties;
import com.automationhub.dto.PromotionApprovalReq1Request;
import com.automationhub.dto.PromotionApprovalReq1Response;
import com.automationhub.dto.PromotionApprovalReq1Response.CaseResult;
import com.automationhub.playwright.actions.ApprovalSubmissionSnapshot;
import com.automationhub.playwright.actions.BackofficeActions;
import com.automationhub.playwright.actions.PromotionApprovalActions;
import com.automationhub.playwright.actions.PromotionToolbarSnapshot;
import com.automationhub.playwright.browser.BrowserFactory;
import com.automationhub.playwright.util.ScreenshotUtil;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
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
 * ISCCR-23944 Req 5 (submit + audit) and Req 6 (lock while submitted).
 * Cases: R5-03 → R5-01 → R5-02 → R6-01.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PromotionApprovalReq56Service {

    private static final DateTimeFormatter RUN_ID = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Pattern COUPON_LINE = Pattern.compile("COUPON=([^;\\s]+);PK=(\\S+)");
    private static final Pattern NO_COUPON_LINE = Pattern.compile("NOCOUPON=([^;\\s]+);PK=(\\S+)");
    private static final List<String> ORDER = List.of("R5-03", "R5-01", "R5-02", "R6-01");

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
        String runId = "ISCCR-23944-REQ56-" + RUN_ID.format(LocalDateTime.now());
        List<CaseResult> cases = new ArrayList<>();
        List<String> shots = new ArrayList<>();
        List<String> videos = new ArrayList<>();
        String couponCode = safe.getCouponPromoCode();
        String noCouponCode = safe.getNoCouponPromoCode();
        String couponPk = null;
        boolean headless = safe.isHeadless() || uatProperties.isPlaywrightHeadless();
        boolean captureVideo = safe.isCaptureVideo();
        Path videoDir = Paths.get("artifacts/videos/" + runId);
        String requestId = "";
        try {
            if (safe.isSeedViaHac() && !StringUtils.hasText(couponCode)) {
                SeededPromos seeded = seedViaHac(env, url, safe, headless);
                couponCode = seeded.couponCode;
                couponPk = seeded.couponPk;
                noCouponCode = first(noCouponCode, seeded.noCouponCode);
            }
        } catch (Exception ex) {
            return fail(env, url, runId, makerUser, ownerUser, couponCode, noCouponCode,
                    "Admin HAC seed failed: " + ex.getMessage(), cases, shots, videos);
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
                PromotionToolbarSnapshot ready = promotionActions.toolbar(page);
                boolean editorReady = ready.submitForApproval()
                        || ready.rawText().toLowerCase(Locale.ROOT).contains("resend approval email")
                        || ready.rawText().toLowerCase(Locale.ROOT).contains("rule properties")
                        || ready.rawText().toLowerCase(Locale.ROOT).contains("submitted for approval");
                if (!editorReady) {
                    promotionActions.openPromotion(page, couponCode, couponPk);
                    ready = promotionActions.toolbar(page);
                    editorReady = ready.submitForApproval()
                            || ready.rawText().toLowerCase(Locale.ROOT).contains("resend approval email")
                            || ready.rawText().toLowerCase(Locale.ROOT).contains("rule properties")
                            || ready.rawText().toLowerCase(Locale.ROOT).contains("submitted for approval");
                }
                if (!editorReady) {
                    throw new RuntimeException("Coupon editor did not open for Req 5/6. " + ready.excerpt());
                }
                if (want(tests, "R5-03") && !ready.submitForApproval()) {
                    throw new RuntimeException("R5-03 needs a draft coupon with Submit for approval. "
                            + "Re-seed or use a fresh coupon. " + ready.excerpt());
                }

                if (want(tests, "R5-03")) {
                    String dialogText = promotionActions.submitWithoutSelectingOwner(page);
                    String shot = shot(page, runId, "R5-03-no-owner", shots);
                    String lower = dialogText.toLowerCase(Locale.ROOT);
                    boolean blocked = lower.contains("select one control owner")
                            || lower.contains("select a control owner")
                            || (lower.contains("select") && lower.contains("before submitting"));
                    if (!blocked) {
                        throw new RuntimeException("R5-03: expected block when no Control Owner selected. Dialog:\n"
                                + dialogText);
                    }
                    Locator openDialog = page.locator(".z-window").filter(
                            new Locator.FilterOptions().setHasText("Control Owners"));
                    if (openDialog.count() > 0) {
                        promotionActions.closeSubmitDialog(page, openDialog.first());
                    } else {
                        page.keyboard().press("Escape");
                        page.waitForTimeout(400);
                    }
                    if (!promotionActions.toolbar(page).submitForApproval()) {
                        throw new RuntimeException("R5-03: promotion must stay submittable after blocked attempt");
                    }
                    cases.add(ok("R5-03", shot, "blocked=no-owner",
                            "AC5.3: Submit without Control Owner is blocked; no approval request created"));
                }

                if (want(tests, "R5-01")) {
                    if (promotionActions.toolbar(page).submitForApproval()) {
                        promotionActions.submitForApproval(page);
                    }
                    ApprovalSubmissionSnapshot snap = promotionActions.approvalSubmission(page);
                    String shot = shot(page, runId, "R5-01-submitted-audit", shots);
                    if (!StringUtils.hasText(snap.requestId()) || !snap.requestId().startsWith("PR-")) {
                        throw new RuntimeException("R5-01: Unique Identifier (approvalRequestId) missing. Approval tab:\n"
                                + snap.excerpt());
                    }
                    if (!snap.submittedStatus()) {
                        throw new RuntimeException("R5-01: expected Submitted status on Approval tab. " + snap.excerpt());
                    }
                    requestId = snap.requestId();
                    String hac = assertAudit(env, url, safe, headless, couponCode, requestId);
                    if (!hac.contains("OK=AUDIT") || !hac.contains("STATUS=SUBMITTED")) {
                        throw new RuntimeException("R5-01: HAC audit assert failed:\n" + hac);
                    }
                    if (!hac.contains("REQUEST=" + requestId) && !hac.contains("AUDITREQUEST=" + requestId)) {
                        throw new RuntimeException("R5-01: HAC requestId mismatch. BO=" + requestId + "\n" + hac);
                    }
                    cases.add(ok("R5-01", shot, "id=" + requestId,
                            "AC5.1: Unique Identifier + Maker/recipients/status on Approval tab and PromotionApprovalAudit"));
                }

                if (want(tests, "R5-02")) {
                    if (!StringUtils.hasText(requestId)) {
                        ApprovalSubmissionSnapshot snap = promotionActions.approvalSubmission(page);
                        requestId = snap.requestId();
                    }
                    PromotionToolbarSnapshot toolbar = promotionActions.toolbar(page);
                    String shot = shot(page, runId, "R5-02-no-duplicate", shots);
                    if (toolbar.submitForApproval()) {
                        throw new RuntimeException("R5-02: Submit for approval must be hidden after submit (no duplicate). "
                                + toolbar.excerpt());
                    }
                    ApprovalSubmissionSnapshot again = promotionActions.approvalSubmission(page);
                    if (StringUtils.hasText(requestId) && StringUtils.hasText(again.requestId())
                            && !requestId.equals(again.requestId())) {
                        throw new RuntimeException("R5-02: approvalRequestId changed on reopen — possible duplicate. "
                                + "was=" + requestId + " now=" + again.requestId());
                    }
                    cases.add(ok("R5-02", shot, "id=" + requestId,
                            "AC5.2: No second active Submit; Unique Identifier unchanged"));
                }

                if (want(tests, "R6-01")) {
                    if (!promotionActions.hasApprovalStatus(page, "Submitted", "SUBMITTED")) {
                        // ensure we're on submitted promo
                        promotionActions.openApprovalTab(page);
                    }
                    boolean blocked = promotionActions.saveBlockedWhileSubmitted(page);
                    String shot = shot(page, runId, "R6-01-save-blocked", shots);
                    if (!blocked) {
                        throw new RuntimeException(
                                "R6-01/AC7.1: Save must be disabled or hidden while Submitted for Approval. Body:\n"
                                        + promotionActions.visibleBody(page).substring(0,
                                        Math.min(800, promotionActions.visibleBody(page).length())));
                    }
                    cases.add(ok("R6-01", shot, "save=blocked",
                            "AC7.1: Maker cannot update/save while Submitted for Approval"));
                }
            } finally {
                saveVideo(page, captureVideo, videoDir, videos, "maker-req56.webm");
                ctx.close();
            }
            browser.close();
        } catch (Exception ex) {
            log.warn("ISCCR-23944 Req 5/6 failed: {}", ex.getMessage());
            return fail(env, url, runId, makerUser, ownerUser, couponCode, noCouponCode,
                    ex.getMessage(), cases, shots, videos);
        }
        boolean ok = !cases.isEmpty() && cases.stream().allMatch(CaseResult::isOk);
        return PromotionApprovalReq1Response.builder()
                .ok(ok)
                .env(env)
                .backofficeUrl(url)
                .runId(runId)
                .makerUsername(makerUser)
                .ownerUsername(ownerUser)
                .couponPromoCode(couponCode)
                .noCouponPromoCode(noCouponCode)
                .cases(cases)
                .screenshots(shots)
                .videos(videos)
                .build();
    }

    private String assertAudit(String env, String backofficeUrl, PromotionApprovalReq1Request request,
                               boolean headless, String code, String requestId) {
        String template;
        try {
            template = new String(new ClassPathResource("hac/assert-promo-approval-audit.groovy").getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new RuntimeException("Could not load assert-promo-approval-audit.groovy", ex);
        }
        String script = template.replace("__CODE__", code).replace("__REQUEST_ID__", requestId == null ? "" : requestId);
        String hacUrl = PromotionApprovalReq1Service.looksLikeLocalHybris(backofficeUrl)
                ? trimSlash(backofficeUrl).replace("/backoffice", "")
                : hacGroovyRunner.resolveHacUrl(env, null);
        String user = StringUtils.hasText(request.getHacUsername()) ? request.getHacUsername() : "admin";
        String password = StringUtils.hasText(request.getHacPassword()) ? request.getHacPassword() : "nimda";
        return hacGroovyRunner.execute(HacGroovyRunner.Run.builder()
                .env(env)
                .hacUrl(hacUrl)
                .username(user)
                .password(password)
                .script(script)
                .commit(false)
                .headless(headless)
                .timeoutSeconds(90)
                .build());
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
                || t.toUpperCase(Locale.ROOT).startsWith("R4")));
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
            log.warn("Could not save Req 5/6 video: {}", ex.getMessage());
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
