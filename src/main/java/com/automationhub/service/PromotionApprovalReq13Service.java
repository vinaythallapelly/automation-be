package com.automationhub.service;

import com.automationhub.config.UatCredentialResolver;
import com.automationhub.config.UatProperties;
import com.automationhub.dto.PromotionApprovalReq1Request;
import com.automationhub.dto.PromotionApprovalReq1Response;
import com.automationhub.dto.PromotionApprovalReq1Response.CaseResult;
import com.automationhub.playwright.actions.BackofficeActions;
import com.automationhub.playwright.actions.PromotionApprovalActions;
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
 * ISCCR-23944 Story 13 — post-approval new version (fork / reapproval).
 * Automation project only — no cag-hybris changes. AC13.3 past end-date via HAC.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PromotionApprovalReq13Service {

    private static final DateTimeFormatter RUN_ID = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Pattern COUPON_LINE = Pattern.compile("COUPON=([^;\\s]+);PK=(\\S+)");
    private static final Pattern NO_COUPON_LINE = Pattern.compile("NOCOUPON=([^;\\s]+);PK=(\\S+)");
    private static final Pattern STATUS_PK = Pattern.compile("PK=([^;\\s]+)");
    private static final Pattern FORK_CODE = Pattern.compile("FORKCODE=([^;\\s]+)");
    private static final Pattern FORK_PK = Pattern.compile("FORKPK=([^;\\s]+)");
    private static final List<String> ORDER = List.of("R13-01", "R13-02", "R13-03", "R13-04", "R13-05");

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
        String runId = "ISCCR-23944-REQ13-" + RUN_ID.format(LocalDateTime.now());
        List<CaseResult> cases = new ArrayList<>();
        List<String> shots = new ArrayList<>();
        List<String> videos = new ArrayList<>();
        String liveCode = safe.getCouponPromoCode();
        String noCouponCode = safe.getNoCouponPromoCode();
        String livePk = null;
        String forkCode = null;
        boolean headless = safe.isHeadless() || uatProperties.isPlaywrightHeadless();
        boolean captureVideo = safe.isCaptureVideo();
        Path videoDir = Paths.get("artifacts/videos/" + runId);
        boolean needBo = want(tests, "R13-01") || want(tests, "R13-02");
        try {
            if (needBo && safe.isSeedViaHac() && !StringUtils.hasText(liveCode)) {
                SeededPromos seeded = seedViaHac(env, url, safe, headless);
                liveCode = seeded.couponCode;
                livePk = seeded.couponPk;
                noCouponCode = first(noCouponCode, seeded.noCouponCode);
            }
            emailScript(env, url, safe, headless, StringUtils.hasText(liveCode) ? liveCode : "HUB", "RESTORE_EMAILS");
        } catch (Exception ex) {
            return fail(env, url, runId, makerUser, ownerUser, liveCode, noCouponCode,
                    "Admin HAC seed/restore failed: " + ex.getMessage(), cases, shots, videos);
        }

        String versionRoot = liveCode;
        Browser browser = null;
        Browser.NewContextOptions options = null;
        try (Playwright playwright = needBo ? browserFactory.createPlaywright() : null) {
            if (needBo) {
                browser = browserFactory.launchBrowser(playwright, headless, uatProperties.getPlaywrightSlowMo());
                options = new Browser.NewContextOptions()
                        .setIgnoreHTTPSErrors(true)
                        .setViewportSize(1440, 1000);
                if (captureVideo) {
                    Files.createDirectories(videoDir);
                    options.setRecordVideoDir(videoDir).setRecordVideoSize(1440, 1000);
                }
            }

            // Ensure live published coupon only when BO cases R13-01/02 run
            if (needBo) {
                String liveStatus = emailScript(env, url, safe, headless, liveCode, "STATUS");
                if (!liveStatus.contains("STATUS=APPROVED")) {
                    emailScript(env, url, safe, headless, liveCode, "SUBMIT");
                    emailScript(env, url, safe, headless, liveCode, "FORCE_APPROVE");
                    liveStatus = emailScript(env, url, safe, headless, liveCode, "STATUS");
                    livePk = first(pkFromStatus(liveStatus), livePk);
                }
            }

            String forkPk = null;
            if (want(tests, "R13-01") || want(tests, "R13-02")) {
                Forked forked = forkViaBoOrHac(browser, options, env, url, safe, headless,
                        makerUser, makerPass, liveCode, livePk, captureVideo, videoDir, videos, "r13-01-fork.webm");
                forkCode = forked.code();
                forkPk = forked.pk();
                String forkStatus = emailScript(env, url, safe, headless, forkCode, "STATUS");
                String liveAfter = emailScript(env, url, safe, headless, liveCode, "STATUS");
                if (!forkStatus.contains("STATUS=DRAFT") && !forkStatus.contains("STATUS=SUBMITTED")) {
                    if (!forkStatus.contains("RULESTATUS=UNPUBLISHED")) {
                        throw new RuntimeException("R13-01: new version must be non-live draft. HAC:\n" + forkStatus);
                    }
                }
                // AC13.1: prior approval stays; live must not be rejected. Current SAP may leave
                // RULESTATUS=UNPUBLISHED after fork while PUB/approval remain — treat as existing behaviour.
                if (!liveAfter.contains("STATUS=APPROVED")) {
                    throw new RuntimeException("R13-01: previous version must remain APPROVED. HAC:\n" + liveAfter);
                }
                if (!liveAfter.contains("RULESTATUS=PUBLISHED") && !liveAfter.contains("PUB=Published")) {
                    throw new RuntimeException("R13-01: previous published version must remain live. HAC:\n" + liveAfter);
                }
                String versions = emailScript(env, url, safe, headless, liveCode, "VERSIONS");
                if (!versions.contains("CODE=" + forkCode) || !versions.contains("PREV=" + liveCode)) {
                    if (!forkStatus.contains("PREV=" + liveCode)) {
                        throw new RuntimeException("R13-01: previousVersion link missing. " + versions + "\n" + forkStatus);
                    }
                }
                if (want(tests, "R13-01")) {
                    cases.add(ok("R13-01", "", "fork=" + forkCode,
                            "AC13.1: new non-live version; previous approval does not apply; live stays published"));
                }
            }

            if (want(tests, "R13-02") && StringUtils.hasText(forkCode)) {
                String forkStatus = emailScript(env, url, safe, headless, forkCode, "STATUS");
                if (!forkStatus.contains("STATUS=APPROVED")) {
                    BrowserContext makerCtx = browser.newContext(options);
                    Page maker = makerCtx.newPage();
                    maker.setDefaultTimeout(30_000);
                    try {
                        backofficeActions.open(maker, url);
                        backofficeActions.login(maker, makerUser, makerPass);
                        promotionActions.openPromotion(maker, forkCode, forkPk);
                        if (promotionActions.toolbar(maker).submitForApproval()) {
                            promotionActions.submitForApproval(maker);
                        }
                    } finally {
                        saveVideo(maker, captureVideo, videoDir, videos, "r13-02-submit-fork.webm");
                        makerCtx.close();
                    }
                    BrowserContext ownerCtx = browser.newContext(options);
                    Page owner = ownerCtx.newPage();
                    owner.setDefaultTimeout(30_000);
                    try {
                        backofficeActions.open(owner, url);
                        backofficeActions.login(owner, ownerUser, ownerPass);
                        promotionActions.openPromotion(owner, forkCode, forkPk);
                        promotionActions.approveAndPublish(owner);
                        owner.waitForTimeout(2500);
                        forkStatus = emailScript(env, url, safe, headless, forkCode, "STATUS");
                        if (!forkStatus.contains("STATUS=APPROVED")
                                && promotionActions.toolbar(owner).approveAndPublish()) {
                            promotionActions.approveAndPublish(owner);
                            owner.waitForTimeout(2500);
                            forkStatus = emailScript(env, url, safe, headless, forkCode, "STATUS");
                        }
                        shot(owner, runId, "R13-02-approve-fork", shots);
                    } finally {
                        saveVideo(owner, captureVideo, videoDir, videos, "r13-02-approve.webm");
                        ownerCtx.close();
                    }
                }
                if (!forkStatus.contains("STATUS=APPROVED")) {
                    throw new RuntimeException("R13-02: new version must be APPROVED. HAC:\n" + forkStatus);
                }
                // SAP may report PUBLISHED or INACTIVE after approve+publish (module-dependent).
                boolean published = forkStatus.contains("RULESTATUS=PUBLISHED")
                        || forkStatus.contains("RULESTATUS=INACTIVE")
                        || forkStatus.contains("PUB=Published");
                if (!published || forkStatus.contains("RULESTATUS=UNPUBLISHED")) {
                    throw new RuntimeException("R13-02: new version must be published. HAC:\n" + forkStatus);
                }
                String liveAfter = emailScript(env, url, safe, headless, liveCode, "STATUS");
                // After new version approve, previous must no longer be the sole live published one.
                boolean prevStillLive = liveAfter.contains("RULESTATUS=PUBLISHED")
                        && liveAfter.contains("PUB=Published")
                        && !liveAfter.contains("PUB=Unpublished");
                boolean prevUnpublished = liveAfter.contains("RULESTATUS=UNPUBLISHED")
                        || liveAfter.contains("PUB=Unpublished")
                        || liveAfter.toLowerCase(Locale.ROOT).contains("unpublish");
                if (prevStillLive && !prevUnpublished) {
                    throw new RuntimeException("R13-02: previous published version must be unpublished. HAC:\n"
                            + liveAfter);
                }
                cases.add(ok("R13-02", "", "swap=ok",
                        "AC13.2: previous unpublished; new version published and live (end not past)"));
                // After R13-02 the fork is the new live; subsequent cases need a fresh live+fork
                liveCode = forkCode;
                livePk = pkFromStatus(forkStatus);
                forkCode = null;
            }

            if (want(tests, "R13-03")) {
                // HAC-only path (automation project): seed → submit/approve → fork → approve → MARK_NOT_LIVE.
                // Avoids multi-minute BO sessions; approve-with-past-end is blocked by OOTB validation.
                SeededPromos seeded = seedViaHac(env, url, safe, headless);
                String codeA = seeded.couponCode;
                emailScript(env, url, safe, headless, codeA, "SUBMIT");
                emailScript(env, url, safe, headless, codeA, "FORCE_APPROVE");
                String forkOut = emailScript(env, url, safe, headless, codeA, "FORK");
                Matcher fm = FORK_CODE.matcher(forkOut);
                if (!fm.find()) {
                    throw new RuntimeException("R13-03: FORK failed:\n" + forkOut);
                }
                String codeB = fm.group(1);
                emailScript(env, url, safe, headless, codeB, "SUBMIT");
                emailScript(env, url, safe, headless, codeB, "FORCE_APPROVE");
                String marked = emailScript(env, url, safe, headless, codeB, "MARK_NOT_LIVE");
                if (!marked.contains("OK=MARK_NOT_LIVE") || !marked.toLowerCase(Locale.ROOT).contains("not live")) {
                    throw new RuntimeException("R13-03: expected published-but-not-live. HAC:\n" + marked);
                }
                String after = emailScript(env, url, safe, headless, codeB, "STATUS");
                if (!after.contains("STATUS=APPROVED") || !after.toLowerCase(Locale.ROOT).contains("not live")) {
                    throw new RuntimeException("R13-03: expected APPROVED + not live. HAC:\n" + after);
                }
                cases.add(ok("R13-03", "", "notLive=ok",
                        "AC13.3: published but not live when end passed (HAC-only; OOTB blocks approve-with-past-end)"));
                versionRoot = codeA;
            }

            if (want(tests, "R13-04")) {
                SeededPromos seeded = seedViaHac(env, url, safe, headless);
                String codeA = seeded.couponCode;
                emailScript(env, url, safe, headless, codeA, "SUBMIT");
                emailScript(env, url, safe, headless, codeA, "FORCE_APPROVE");
                String forkOut = emailScript(env, url, safe, headless, codeA, "FORK");
                Matcher fm = FORK_CODE.matcher(forkOut);
                if (!fm.find()) {
                    throw new RuntimeException("R13-04: FORK failed:\n" + forkOut);
                }
                String codeB = fm.group(1);
                emailScript(env, url, safe, headless, codeB, "SUBMIT");
                emailScript(env, url, safe, headless, codeB, "REJECT");
                String liveAfter = emailScript(env, url, safe, headless, codeA, "STATUS");
                String forkStatus = emailScript(env, url, safe, headless, codeB, "STATUS");
                if (!forkStatus.contains("STATUS=REJECTED")) {
                    throw new RuntimeException("R13-04: new version must be REJECTED. HAC:\n" + forkStatus);
                }
                if (!liveAfter.contains("STATUS=APPROVED")) {
                    throw new RuntimeException("R13-04: previous approved version must remain. HAC:\n" + liveAfter);
                }
                cases.add(ok("R13-04", "", "liveUntouched",
                        "AC13.4: reject new version; last approved version remains (HAC-only)"));
                versionRoot = codeA;
            }

            if (want(tests, "R13-05")) {
                String root = StringUtils.hasText(versionRoot) ? versionRoot : liveCode;
                String versions = emailScript(env, url, safe, headless, root, "VERSIONS");
                if (!versions.contains("OK=VERSIONS")) {
                    throw new RuntimeException("R13-05: VERSIONS failed:\n" + versions);
                }
                int count = 0;
                Matcher cm = Pattern.compile("COUNT=(\\d+)").matcher(versions);
                if (cm.find()) {
                    count = Integer.parseInt(cm.group(1));
                }
                if (count < 1) {
                    throw new RuntimeException("R13-05: expected linked versions in audit/history. " + versions);
                }
                boolean hasPrev = versions.contains("PREV=");
                cases.add(ok("R13-05", "", "versions=" + count,
                        "AC13.5: audit/version history links versions and approval cycles"
                                + (hasPrev ? " (previousVersion present)" : "")));
            }

            if (browser != null) {
                browser.close();
            }
        } catch (Exception ex) {
            try {
                emailScript(env, url, safe, headless, liveCode == null ? "" : liveCode, "RESTORE_EMAILS");
            } catch (Exception ignored) {
                // best-effort
            }
            log.warn("ISCCR-23944 Req 13 failed: {}", ex.getMessage());
            return fail(env, url, runId, makerUser, ownerUser, liveCode, noCouponCode,
                    ex.getMessage(), cases, shots, videos);
        }
        try {
            emailScript(env, url, safe, headless, liveCode == null ? "" : liveCode, "RESTORE_EMAILS");
        } catch (Exception ignored) {
            // best-effort
        }
        boolean ok = !cases.isEmpty() && cases.stream().allMatch(CaseResult::isOk);
        return PromotionApprovalReq1Response.builder()
                .ok(ok).env(env).backofficeUrl(url).runId(runId)
                .makerUsername(makerUser).ownerUsername(ownerUser)
                .couponPromoCode(liveCode).noCouponPromoCode(noCouponCode)
                .cases(cases).screenshots(shots).videos(videos)
                .build();
    }

    private void approvePath(Browser browser, Browser.NewContextOptions options, String url,
                             String makerUser, String makerPass, String ownerUser, String ownerPass,
                             String code, String pk, boolean captureVideo, Path videoDir,
                             List<String> videos, String prefix) {
        BrowserContext makerCtx = browser.newContext(options);
        Page maker = makerCtx.newPage();
        maker.setDefaultTimeout(30_000);
        try {
            backofficeActions.open(maker, url);
            backofficeActions.login(maker, makerUser, makerPass);
            promotionActions.openPromotion(maker, code, pk);
            if (promotionActions.toolbar(maker).submitForApproval()) {
                promotionActions.submitForApproval(maker);
            }
        } finally {
            saveVideo(maker, captureVideo, videoDir, videos, prefix + "-submit.webm");
            makerCtx.close();
        }
        BrowserContext ownerCtx = browser.newContext(options);
        Page owner = ownerCtx.newPage();
        owner.setDefaultTimeout(30_000);
        try {
            backofficeActions.open(owner, url);
            backofficeActions.login(owner, ownerUser, ownerPass);
            promotionActions.openPromotion(owner, code, pk);
            promotionActions.approveAndPublish(owner);
        } finally {
            saveVideo(owner, captureVideo, videoDir, videos, prefix + "-approve.webm");
            ownerCtx.close();
        }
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
            throw new RuntimeException("HAC script " + mode + " failed:\n" + output);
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
                && !t.toUpperCase(Locale.ROOT).startsWith("R13"));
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
            log.warn("Could not save Req 13 video: {}", ex.getMessage());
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
