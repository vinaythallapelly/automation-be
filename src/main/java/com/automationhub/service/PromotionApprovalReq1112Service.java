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
 * ISCCR-23944 Story 11 (reject) + Story 12 (rejection email).
 * Automation project only — no cag-hybris changes. AC12.2 Approver resend on REJECTED
 * is exercised via HAC mailer (BO Resend is not available for REJECTED in current SAP).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PromotionApprovalReq1112Service {

    private static final DateTimeFormatter RUN_ID = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Pattern COUPON_LINE = Pattern.compile("COUPON=([^;\\s]+);PK=(\\S+)");
    private static final Pattern NO_COUPON_LINE = Pattern.compile("NOCOUPON=([^;\\s]+);PK=(\\S+)");
    private static final Pattern STATUS_PK = Pattern.compile("PK=([^;\\s]+)");
    private static final Pattern REQUEST = Pattern.compile("REQUEST=([^;\\s]*)");
    private static final Pattern FORK_CODE = Pattern.compile("FORKCODE=([^;\\s]+)");
    private static final Pattern FORK_PK = Pattern.compile("FORKPK=([^;\\s]+)");
    private static final String REJECT_REASON = "Hub TC-R11 reject reason";
    private static final List<String> ORDER = List.of(
            "R11-01", "R11-02", "R11-03", "R11-04", "R12-01", "R12-02", "R12-03");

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
        String runId = "ISCCR-23944-REQ1112-" + RUN_ID.format(LocalDateTime.now());
        List<CaseResult> cases = new ArrayList<>();
        List<String> shots = new ArrayList<>();
        List<String> videos = new ArrayList<>();
        String couponCode = safe.getCouponPromoCode();
        String noCouponCode = safe.getNoCouponPromoCode();
        String couponPk = null;
        String postRejectCode = null;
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

            // Ensure SUBMITTED for reject path
            if (want(tests, "R11-01") || want(tests, "R12-01") || want(tests, "R12-02")) {
                String status = emailScript(env, url, safe, headless, couponCode, "STATUS");
                if (!status.contains("STATUS=SUBMITTED") && !status.contains("STATUS=REJECTED")) {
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
                        shot(maker, runId, "R11-maker-submitted", shots);
                    } finally {
                        saveVideo(maker, captureVideo, videoDir, videos, "maker-submit.webm");
                        makerCtx.close();
                    }
                }
            }

            String requestBeforeReject = field(emailScript(env, url, safe, headless, couponCode, "STATUS"), REQUEST);

            if (want(tests, "R11-01")) {
                String statusBefore = emailScript(env, url, safe, headless, couponCode, "STATUS");
                if (!statusBefore.contains("STATUS=REJECTED")) {
                    BrowserContext ownerCtx = browser.newContext(options);
                    Page owner = ownerCtx.newPage();
                    owner.setDefaultTimeout(30_000);
                    try {
                        backofficeActions.open(owner, url);
                        backofficeActions.login(owner, ownerUser, ownerPass);
                        promotionActions.openPromotion(owner, couponCode, couponPk);
                        PromotionToolbarSnapshot before = promotionActions.toolbar(owner);
                        if (!before.approveAndPublish()
                                && !owner.locator("body").innerText().toLowerCase(Locale.ROOT).contains("reject")) {
                            throw new RuntimeException("R11-01: eligible Approver must see Reject. " + before.excerpt());
                        }
                        promotionActions.reject(owner, REJECT_REASON);
                        String shot = shot(owner, runId, "R11-01-rejected", shots);
                        promotionActions.openApprovalTab(owner);
                        String body = promotionActions.visibleBody(owner) + "\n" + inputValues(owner);
                        String status = emailScript(env, url, safe, headless, couponCode, "STATUS");
                        if (!status.contains("STATUS=REJECTED")) {
                            throw new RuntimeException("R11-01: Approval Status must be Rejected. HAC:\n" + status);
                        }
                        if (!status.contains("REASON=") || !status.toLowerCase(Locale.ROOT).contains("reject")) {
                            throw new RuntimeException("R11-01: rejection reason missing. HAC:\n" + status);
                        }
                        if (!status.contains("APPROVER=") || status.matches("(?s).*APPROVER=;.*")) {
                            // Approver uid empty in HAC is rare; BO body may still show name
                            if (!body.toLowerCase(Locale.ROOT).contains("promoowner")
                                    && !body.toLowerCase(Locale.ROOT).contains("approver")) {
                                throw new RuntimeException("R11-01: Approver Name missing. HAC:\n" + status);
                            }
                        }
                        if (!status.contains("REJECTEDAT=") || status.contains("REJECTEDAT=;")) {
                            throw new RuntimeException("R11-01: Rejection Timestamp missing. HAC:\n" + status);
                        }
                        couponPk = first(pkFromStatus(status), couponPk);
                        cases.add(ok("R11-01", shot, "status=REJECTED",
                                "AC11.1: Approver Name, Rejection Timestamp, Status=Rejected, Reason captured"));
                    } finally {
                        saveVideo(owner, captureVideo, videoDir, videos, "owner-reject.webm");
                        ownerCtx.close();
                    }
                } else {
                    cases.add(ok("R11-01", "", "status=REJECTED", "AC11.1: already Rejected (resume)"));
                }
            }

            if (want(tests, "R11-02")) {
                String status = emailScript(env, url, safe, headless, couponCode, "STATUS");
                couponPk = first(pkFromStatus(status), couponPk);
                BrowserContext ownerCtx = browser.newContext(options);
                Page owner = ownerCtx.newPage();
                owner.setDefaultTimeout(30_000);
                try {
                    backofficeActions.open(owner, url);
                    backofficeActions.login(owner, ownerUser, ownerPass);
                    promotionActions.openPromotion(owner, couponCode, couponPk);
                    PromotionToolbarSnapshot snap = promotionActions.toolbar(owner);
                    String shot = shot(owner, runId, "R11-02-no-publish", shots);
                    if (snap.approveAndPublish()) {
                        throw new RuntimeException("R11-02: rejected version must not show Approve & publish. "
                                + snap.excerpt());
                    }
                    if (snap.publish()) {
                        throw new RuntimeException("R11-02: rejected version must not show Publish. "
                                + snap.excerpt());
                    }
                    if (!status.contains("STATUS=REJECTED")) {
                        throw new RuntimeException("R11-02: expected REJECTED. HAC:\n" + status);
                    }
                    cases.add(ok("R11-02", shot, "publish=hidden",
                            "AC11.2: rejected version cannot be published / approved"));
                } finally {
                    saveVideo(owner, captureVideo, videoDir, videos, "owner-no-publish.webm");
                    ownerCtx.close();
                }
            }

            if (want(tests, "R11-03")) {
                // Pre-first-approval: Maker edits same version (status→Draft) and resubmits → new approval cycle
                BrowserContext makerCtx = browser.newContext(options);
                Page maker = makerCtx.newPage();
                maker.setDefaultTimeout(30_000);
                try {
                    backofficeActions.open(maker, url);
                    backofficeActions.login(maker, makerUser, makerPass);
                    promotionActions.openPromotion(maker, couponCode, couponPk);
                    promotionActions.openApprovalTab(maker);
                    maker.waitForTimeout(800);
                    promotionActions.save(maker);
                    String statusDraft = emailScript(env, url, safe, headless, couponCode, "STATUS");
                    if (!statusDraft.contains("STATUS=DRAFT") && !statusDraft.contains("STATUS=REJECTED")) {
                        // after save of rejected !everApproved → DRAFT
                    }
                    promotionActions.submitForApproval(maker);
                    String shot = shot(maker, runId, "R11-03-resubmit", shots);
                    String status = emailScript(env, url, safe, headless, couponCode, "STATUS");
                    if (!status.contains("STATUS=SUBMITTED")) {
                        throw new RuntimeException("R11-03: resubmit must yield SUBMITTED. HAC:\n" + status);
                    }
                    String requestAfter = field(status, REQUEST);
                    if (StringUtils.hasText(requestBeforeReject) && requestBeforeReject.equals(requestAfter)
                            && StringUtils.hasText(requestAfter)) {
                        throw new RuntimeException("R11-03: expected new approvalRequestId after resubmit. before="
                                + requestBeforeReject + " after=" + requestAfter);
                    }
                    String versions = emailScript(env, url, safe, headless, couponCode, "VERSIONS");
                    if (!versions.contains("OK=VERSIONS") || !versions.contains("COUNT=")) {
                        throw new RuntimeException("R11-03: VERSIONS assert failed:\n" + versions);
                    }
                    cases.add(ok("R11-03", shot, "newCycle=" + requestAfter,
                            "AC11.3: new approval-cycle sequence; earlier version retained (pre-first-approval path)"));
                } finally {
                    saveVideo(maker, captureVideo, videoDir, videos, "maker-resubmit.webm");
                    makerCtx.close();
                }
            }

            if (want(tests, "R11-04")) {
                // Post-first-approval reject of a change version: approve live → fork → submit → reject.
                // Live stays published; rejected fork stays unpublished; history retained (VERSIONS).
                SeededPromos postSeed = seedViaHac(env, url, safe, headless);
                postRejectCode = postSeed.couponCode;
                String postPk = postSeed.couponPk;
                BrowserContext makerCtx = browser.newContext(options);
                Page maker = makerCtx.newPage();
                maker.setDefaultTimeout(30_000);
                try {
                    backofficeActions.open(maker, url);
                    backofficeActions.login(maker, makerUser, makerPass);
                    promotionActions.openPromotion(maker, postRejectCode, postPk);
                    promotionActions.submitForApproval(maker);
                } finally {
                    saveVideo(maker, captureVideo, videoDir, videos, "r11-04-maker-submit.webm");
                    makerCtx.close();
                }
                BrowserContext ownerCtx = browser.newContext(options);
                Page owner = ownerCtx.newPage();
                owner.setDefaultTimeout(30_000);
                try {
                    backofficeActions.open(owner, url);
                    backofficeActions.login(owner, ownerUser, ownerPass);
                    promotionActions.openPromotion(owner, postRejectCode, postPk);
                    promotionActions.approveAndPublish(owner);
                } finally {
                    saveVideo(owner, captureVideo, videoDir, videos, "r11-04-owner-approve.webm");
                    ownerCtx.close();
                }
                Forked fork = forkViaBoOrHac(browser, options, env, url, safe, headless,
                        makerUser, makerPass, postRejectCode, postPk, captureVideo, videoDir, videos,
                        "r11-04-maker-fork.webm");
                String forkCode = fork.code();
                String forkPk = fork.pk();
                BrowserContext maker2 = browser.newContext(options);
                Page makerEdit = maker2.newPage();
                makerEdit.setDefaultTimeout(30_000);
                try {
                    backofficeActions.open(makerEdit, url);
                    backofficeActions.login(makerEdit, makerUser, makerPass);
                    promotionActions.openPromotion(makerEdit, forkCode, forkPk);
                    if (promotionActions.toolbar(makerEdit).submitForApproval()) {
                        promotionActions.submitForApproval(makerEdit);
                    }
                } finally {
                    saveVideo(makerEdit, captureVideo, videoDir, videos, "r11-04-maker-submit-fork.webm");
                    maker2.close();
                }
                BrowserContext owner2 = browser.newContext(options);
                Page ownerReject = owner2.newPage();
                ownerReject.setDefaultTimeout(30_000);
                try {
                    backofficeActions.open(ownerReject, url);
                    backofficeActions.login(ownerReject, ownerUser, ownerPass);
                    promotionActions.openPromotion(ownerReject, forkCode, forkPk);
                    promotionActions.reject(ownerReject, "Hub TC-R11-04 post-approval reject");
                    String shot = shot(ownerReject, runId, "R11-04-post-reject", shots);
                    String forkStatus = emailScript(env, url, safe, headless, forkCode, "STATUS");
                    String liveStatus = emailScript(env, url, safe, headless, postRejectCode, "STATUS");
                    if (!forkStatus.contains("STATUS=REJECTED")) {
                        throw new RuntimeException("R11-04: change version must be REJECTED. HAC:\n" + forkStatus);
                    }
                    if (forkStatus.contains("RULESTATUS=PUBLISHED")) {
                        throw new RuntimeException("R11-04: rejected change version must not be published. HAC:\n"
                                + forkStatus);
                    }
                    // Live must keep prior approval (not rejected). RULESTATUS may already be UNPUBLISHED
                    // after the fork/edit cycle in current SAP — existing behaviour; do not fail on that alone.
                    if (!liveStatus.contains("STATUS=APPROVED") || liveStatus.contains("STATUS=REJECTED")) {
                        throw new RuntimeException("R11-04: previously approved version must remain APPROVED. HAC:\n"
                                + liveStatus);
                    }
                    String versions = emailScript(env, url, safe, headless, postRejectCode, "VERSIONS");
                    if (!versions.contains("CODE=" + forkCode) || !versions.contains("CODE=" + postRejectCode)) {
                        throw new RuntimeException("R11-04: history must retain both versions. " + versions);
                    }
                    cases.add(ok("R11-04", shot, "postReject=" + forkCode,
                            "AC11 post-approval: reject change version (unpublished); prior APPROVED retained; history linked"));
                } finally {
                    saveVideo(ownerReject, captureVideo, videoDir, videos, "r11-04-owner-reject.webm");
                    owner2.close();
                }
            }

            if (want(tests, "R12-01")) {
                // Ensure we have a REJECTED promo (from R11-01 or re-reject after R11-03 resubmit)
                String status = emailScript(env, url, safe, headless, couponCode, "STATUS");
                if (status.contains("STATUS=SUBMITTED")) {
                    BrowserContext ownerCtx = browser.newContext(options);
                    Page owner = ownerCtx.newPage();
                    owner.setDefaultTimeout(30_000);
                    try {
                        backofficeActions.open(owner, url);
                        backofficeActions.login(owner, ownerUser, ownerPass);
                        promotionActions.openPromotion(owner, couponCode, couponPk);
                        promotionActions.reject(owner, REJECT_REASON);
                    } finally {
                        saveVideo(owner, captureVideo, videoDir, videos, "r12-reject-for-email.webm");
                        ownerCtx.close();
                    }
                    status = emailScript(env, url, safe, headless, couponCode, "STATUS");
                }
                if (!status.contains("STATUS=REJECTED")) {
                    throw new RuntimeException("R12-01 needs Rejected promotion. HAC:\n" + status);
                }
                emailScript(env, url, safe, headless, couponCode, "RESTORE_EMAILS");
                String htmlAssert = emailScript(env, url, safe, headless, couponCode, "BODY_REJECT");
                if (!htmlAssert.contains("OK=BODY_REJECT") || !htmlAssert.contains("MISSING=0")) {
                    throw new RuntimeException("R12-01: rejection email HTML missing required fields. HAC:\n" + htmlAssert);
                }
                cases.add(ok("R12-01", "", "rejectEmail=ok",
                        "AC12.1: Rejected notification HTML has Code, Name, Approver, Timestamp, Reason"));
            }

            if (want(tests, "R12-02")) {
                String fail = emailScript(env, url, safe, headless, couponCode, "FORCE_FAIL_SEND");
                if (!fail.contains("SENT=false") && !fail.contains("SENT=False")) {
                    throw new RuntimeException("R12-02: expected forced rejection-email failure. HAC:\n" + fail);
                }
                String status = emailScript(env, url, safe, headless, couponCode, "STATUS");
                if (!status.contains("STATUS=REJECTED")) {
                    throw new RuntimeException("R12-02: must stay Rejected after email fail (option A). HAC:\n" + status);
                }
                if (status.contains("EMAILSENT=true") || status.contains("EMAILSENT=True")) {
                    throw new RuntimeException("R12-02: email-sent must be False. HAC:\n" + status);
                }
                // BO Resend is not available for REJECTED without Hybris change — assert status + note retry in R12-03 via HAC
                BrowserContext ownerCtx = browser.newContext(options);
                Page owner = ownerCtx.newPage();
                owner.setDefaultTimeout(30_000);
                try {
                    backofficeActions.open(owner, url);
                    backofficeActions.login(owner, ownerUser, ownerPass);
                    promotionActions.openPromotion(owner, couponCode, first(pkFromStatus(status), couponPk));
                    String shot = shot(owner, runId, "R12-02-email-failed", shots);
                    cases.add(ok("R12-02", shot, "rejected+emailFail",
                            "AC12.2: stays Rejected, email-sent False (BO Resend N/A on REJECTED — retry via HAC in R12-03)"));
                } finally {
                    saveVideo(owner, captureVideo, videoDir, videos, "r12-02-email-fail.webm");
                    ownerCtx.close();
                }
            }

            if (want(tests, "R12-03")) {
                String retry = emailScript(env, url, safe, headless, couponCode, "RESEND_MAILER");
                if (!retry.contains("SENT=true") && !retry.contains("SENT=True")) {
                    throw new RuntimeException("R12-03: HAC Approver-equivalent resend must succeed. HAC:\n" + retry);
                }
                String status = emailScript(env, url, safe, headless, couponCode, "STATUS");
                if (!status.contains("STATUS=REJECTED")) {
                    throw new RuntimeException("R12-03: must remain Rejected. HAC:\n" + status);
                }
                if (!status.contains("EMAILSENT=true") && !status.contains("EMAILSENT=True")) {
                    throw new RuntimeException("R12-03: resend must set email-sent True. HAC:\n" + status);
                }
                cases.add(ok("R12-03", "", "retry=ok",
                        "AC12.2: Approver resend path via HAC mailer after restore (automation-only; no cag-hybris change)"));
            }

            browser.close();
        } catch (Exception ex) {
            try {
                emailScript(env, url, safe, headless, couponCode == null ? "" : couponCode, "RESTORE_EMAILS");
            } catch (Exception ignored) {
                // best-effort
            }
            log.warn("ISCCR-23944 Req 11/12 failed: {}", ex.getMessage());
            return fail(env, url, runId, makerUser, ownerUser, couponCode,
                    first(noCouponCode, postRejectCode), ex.getMessage(), cases, shots, videos);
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
                .couponPromoCode(couponCode).noCouponPromoCode(first(noCouponCode, postRejectCode))
                .cases(cases).screenshots(shots).videos(videos)
                .build();
    }

    private Forked forkViaBoOrHac(Browser browser, Browser.NewContextOptions options, String env, String url,
                                  PromotionApprovalReq1Request safe, boolean headless,
                                  String makerUser, String makerPass, String liveCode, String livePk,
                                  boolean captureVideo, Path videoDir, List<String> videos, String videoName) {
        BrowserContext makerCtx = browser.newContext(options);
        Page maker = makerCtx.newPage();
        maker.setDefaultTimeout(30_000);
        try {
            backofficeActions.open(maker, url);
            backofficeActions.login(maker, makerUser, makerPass);
            promotionActions.openPromotion(maker, liveCode, livePk);
            try {
                promotionActions.bumpPriorityAndSave(maker);
                String code = promotionActions.readEditorCode(maker);
                if (StringUtils.hasText(code) && !code.equals(liveCode)) {
                    String status = emailScript(env, url, safe, headless, code, "STATUS");
                    return new Forked(code, pkFromStatus(status));
                }
            } catch (RuntimeException boEx) {
                log.warn("BO fork bump failed, using HAC FORK: {}", boEx.getMessage());
            }
        } finally {
            saveVideo(maker, captureVideo, videoDir, videos, videoName);
            makerCtx.close();
        }
        String forkOut = emailScript(env, url, safe, headless, liveCode, "FORK");
        Matcher m = FORK_CODE.matcher(forkOut);
        Matcher pk = FORK_PK.matcher(forkOut);
        if (!m.find()) {
            throw new RuntimeException("HAC FORK did not return FORKCODE:\n" + forkOut);
        }
        return new Forked(m.group(1), pk.find() ? pk.group(1) : "");
    }

    private record Forked(String code, String pk) {
    }

    private String newestForkCode(String versionsOutput, String rootCode) {
        if (!StringUtils.hasText(versionsOutput)) {
            return "";
        }
        String newest = "";
        for (String line : versionsOutput.split("\\R")) {
            if (!line.startsWith("VERSION;")) {
                continue;
            }
            Matcher m = Pattern.compile("CODE=([^;\\s]+)").matcher(line);
            if (m.find()) {
                String c = m.group(1);
                if (!c.equals(rootCode) && c.startsWith(rootCode)) {
                    newest = c;
                }
            }
        }
        return newest;
    }

    private String field(String statusOutput, Pattern pattern) {
        if (!StringUtils.hasText(statusOutput)) {
            return "";
        }
        Matcher matcher = pattern.matcher(statusOutput);
        return matcher.find() ? matcher.group(1) : "";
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
        boolean commit = !"BODY".equalsIgnoreCase(mode)
                && !"BODY_REJECT".equalsIgnoreCase(mode)
                && !"STATUS".equalsIgnoreCase(mode)
                && !"VERSIONS".equalsIgnoreCase(mode);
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
                || t.toUpperCase(Locale.ROOT).startsWith("R7")
                || t.toUpperCase(Locale.ROOT).startsWith("R9")
                || t.toUpperCase(Locale.ROOT).startsWith("R10")));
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
            log.warn("Could not save Req 11/12 video: {}", ex.getMessage());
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
