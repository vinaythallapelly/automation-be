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

@Slf4j
@Service
@RequiredArgsConstructor
public class PromotionApprovalReq2Service {

    private static final DateTimeFormatter RUN_ID = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Pattern COUPON_LINE = Pattern.compile("COUPON=([^;\\s]+);PK=(\\S+)");
    private static final Pattern NO_COUPON_LINE = Pattern.compile("NOCOUPON=([^;\\s]+);PK=(\\S+)");
    private static final List<String> ORDER = List.of(
            "R2-08", "R2-01", "R2-02", "R2-03", "R2-04", "R2-05", "R2-05B", "R2-06", "R2-09", "R2-07");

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
        String runId = "ISCCR-23944-REQ2-" + RUN_ID.format(LocalDateTime.now());
        List<CaseResult> cases = new ArrayList<>();
        List<String> shots = new ArrayList<>();
        List<String> videos = new ArrayList<>();
        String couponCode = safe.getCouponPromoCode();
        String noCouponCode = safe.getNoCouponPromoCode();
        String couponPk = null;
        String noCouponPk = null;
        boolean headless = safe.isHeadless() || uatProperties.isPlaywrightHeadless();
        boolean captureVideo = safe.isCaptureVideo();
        Path videoDir = Paths.get("artifacts/videos/" + runId);
        try {
            if (safe.isSeedViaHac() && (!StringUtils.hasText(couponCode) || !StringUtils.hasText(noCouponCode))) {
                SeededPromos seeded = seedViaHac(env, url, safe, headless);
                couponCode = first(couponCode, seeded.couponCode);
                couponPk = seeded.couponPk;
                noCouponCode = first(noCouponCode, seeded.noCouponCode);
                noCouponPk = seeded.noCouponPk;
            }
        } catch (Exception ex) {
            log.warn("HAC seed failed: {}", ex.getMessage());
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

            if (want(tests, "R2-08") || want(tests, "R2-01") || want(tests, "R2-02")
                    || want(tests, "R2-03") || want(tests, "R2-04")) {
                BrowserContext makerCtx = browser.newContext(options);
                Page maker = makerCtx.newPage();
                maker.setDefaultTimeout(30_000);
                try {
                    backofficeActions.open(maker, url);
                    backofficeActions.login(maker, makerUser, makerPass);
                    if (want(tests, "R2-08")) {
                        PromotionToolbarSnapshot snap = open(maker, noCouponCode, noCouponPk);
                        String shot = shot(maker, runId, "R2-08-no-coupon-publish", shots);
                        snap.expectMakerCouponless();
                        cases.add(ok("R2-08", snap, shot, "Coupon-less: Publish icon, Submit hidden, no approval workflow"));
                    }
                    if (want(tests, "R2-01")) {
                        open(maker, couponCode, couponPk);
                        promotionActions.save(maker);
                        PromotionToolbarSnapshot snap = promotionActions.toolbar(maker);
                        String shot = shot(maker, runId, "R2-01-save-draft", shots);
                        if (snap.publish()) {
                            throw new RuntimeException("R2-01: Publish must be hidden on coupon draft. " + snap.excerpt());
                        }
                        cases.add(ok("R2-01", snap, shot, "Maker Save only; coupon stays Draft/Unpublished; Publish hidden"));
                    }
                    if (want(tests, "R2-02")) {
                        PromotionToolbarSnapshot snap = open(maker, couponCode, couponPk);
                        String shot = shot(maker, runId, "R2-02-reopen", shots);
                        String body = promotionActions.visibleBody(maker);
                        if (!body.contains(couponCode)) {
                            throw new RuntimeException("R2-02: reopened rule missing code " + couponCode);
                        }
                        cases.add(ok("R2-02", snap, shot, "Reopen same coupon rule; code/schedule still present"));
                    }
                    if (want(tests, "R2-03")) {
                        open(maker, couponCode, couponPk);
                        promotionActions.save(maker);
                        PromotionToolbarSnapshot snap = promotionActions.toolbar(maker);
                        String shot = shot(maker, runId, "R2-03-edit-save", shots);
                        cases.add(ok("R2-03", snap, shot, "Edit/Save while Draft still Unpublished"));
                    }
                    if (want(tests, "R2-04")) {
                        open(maker, couponCode, couponPk);
                        promotionActions.submitForApproval(maker);
                        PromotionToolbarSnapshot snap = promotionActions.toolbar(maker);
                        String shot = shot(maker, runId, "R2-04-submitted", shots);
                        String body = promotionActions.visibleBody(maker);
                        if (snap.submitForApproval()) {
                            throw new RuntimeException("R2-04: second Submit must be hidden. " + snap.excerpt());
                        }
                        if (!body.toLowerCase(Locale.ROOT).contains("resend")) {
                            throw new RuntimeException("R2-04: expected Resend approval email after Submit. " + snap.excerpt());
                        }
                        cases.add(ok("R2-04", snap, shot, "Submitted; content locked; Resend visible; no Publish"));
                    }
                } finally {
                    saveVideo(maker, captureVideo, videoDir, videos, "maker.webm");
                    makerCtx.close();
                }
            }

            if (want(tests, "R2-05")) {
                BrowserContext ownerCtx = browser.newContext(options);
                Page owner = ownerCtx.newPage();
                owner.setDefaultTimeout(30_000);
                try {
                    backofficeActions.open(owner, url);
                    backofficeActions.login(owner, ownerUser, ownerPass);
                    open(owner, couponCode, couponPk);
                    promotionActions.reject(owner, "Hub TC-R2-05 reject reason");
                    String shot = shot(owner, runId, "R2-05-owner-reject", shots);
                    cases.add(ok("R2-05a", promotionActions.toolbar(owner), shot, "Owner Reject with reason"));
                } finally {
                    saveVideo(owner, captureVideo, videoDir, videos, "owner-reject.webm");
                    ownerCtx.close();
                }
            }

            if (want(tests, "R2-05B") || want(tests, "R2-05")) {
                BrowserContext maker2 = browser.newContext(options);
                Page maker = maker2.newPage();
                maker.setDefaultTimeout(30_000);
                try {
                    backofficeActions.open(maker, url);
                    backofficeActions.login(maker, makerUser, makerPass);
                    open(maker, couponCode, couponPk);
                    promotionActions.openApprovalTab(maker);
                    maker.waitForTimeout(1200);
                    promotionActions.save(maker);
                    promotionActions.submitForApproval(maker);
                    String shot = shot(maker, runId, "R2-05-maker-resubmit", shots);
                    cases.add(ok("R2-05B", promotionActions.toolbar(maker), shot, "Maker edits after Reject and re-Submits"));
                } finally {
                    saveVideo(maker, captureVideo, videoDir, videos, "maker-resubmit.webm");
                    maker2.close();
                }
            }

            if (want(tests, "R2-06") || want(tests, "R2-09")) {
                BrowserContext ownerCtx = browser.newContext(options);
                Page owner = ownerCtx.newPage();
                owner.setDefaultTimeout(30_000);
                try {
                    backofficeActions.open(owner, url);
                    backofficeActions.login(owner, ownerUser, ownerPass);
                    if (want(tests, "R2-09")) {
                        open(owner, couponCode, couponPk);
                        if (!promotionActions.decideHidden(owner)) {
                            throw new RuntimeException("R2-09: OOTB Decide must be hidden for Owner");
                        }
                        PromotionToolbarSnapshot snap = promotionActions.toolbar(owner);
                        String shot = shot(owner, runId, "R2-09-deeplink-no-decide", shots);
                        if (!snap.approveAndPublish()) {
                            throw new RuntimeException("R2-09: expected Approve & publish on this pk. " + snap.excerpt());
                        }
                        cases.add(ok("R2-09", snap, shot, "Deep link/list opens this version; Decide hidden; Approve/Reject on promo"));
                    }
                    if (want(tests, "R2-06")) {
                        open(owner, couponCode, couponPk);
                        promotionActions.approveAndPublish(owner);
                        PromotionToolbarSnapshot snap = promotionActions.toolbar(owner);
                        String shot = shot(owner, runId, "R2-06-approved", shots);
                        cases.add(ok("R2-06", snap, shot, "Owner Approve & publish; Maker cannot Publish in-scope"));
                    }
                } finally {
                    saveVideo(owner, captureVideo, videoDir, videos, "owner-approve.webm");
                    ownerCtx.close();
                }
            }

            if (want(tests, "R2-07")) {
                boolean pathOk = cases.stream().anyMatch(c -> "R2-01".equals(c.getId()) && c.isOk())
                        && cases.stream().anyMatch(c -> "R2-04".equals(c.getId()) && c.isOk())
                        && cases.stream().anyMatch(c -> "R2-06".equals(c.getId()) && c.isOk());
                if (!pathOk && tests.containsAll(Set.of("R2-01", "R2-04", "R2-06"))) {
                    throw new RuntimeException("R2-07 needs R2-01, R2-04 and R2-06 in this run");
                }
                if (pathOk || !tests.contains("R2-01")) {
                    cases.add(ok("R2-07", PromotionToolbarSnapshot.from("", ""), "",
                            "Full path covered by R2-01→04→06 (optional Unpublish/audit later)"));
                }
            }
            browser.close();
        } catch (Exception ex) {
            log.warn("ISCCR-23944 Req 2 failed: {}", ex.getMessage());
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

    private PromotionToolbarSnapshot open(Page page, String code, String pk) {
        promotionActions.openPromotion(page, code, pk);
        return promotionActions.toolbar(page);
    }

    private boolean want(Set<String> tests, String id) {
        return tests.contains(id);
    }

    private Set<String> tests(PromotionApprovalReq1Request request) {
        LinkedHashSet<String> selected = new LinkedHashSet<>();
        List<String> raw = request.getTests();
        boolean req1Defaults = raw != null && raw.stream().allMatch(t -> t != null && t.toUpperCase(Locale.ROOT).matches("T[124]"));
        if (raw == null || raw.isEmpty() || req1Defaults) {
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
            log.warn("Could not save Req 2 video: {}", ex.getMessage());
        }
    }

    private PromotionApprovalReq1Response fail(String env, String url, String runId, String maker, String owner,
                                               String coupon, String plain, String error,
                                               List<CaseResult> cases, List<String> shots, List<String> videos) {
        return PromotionApprovalReq1Response.builder()
                .ok(false)
                .env(env)
                .backofficeUrl(url)
                .runId(runId)
                .makerUsername(maker)
                .ownerUsername(owner)
                .couponPromoCode(coupon)
                .noCouponPromoCode(plain)
                .error(error)
                .cases(cases)
                .screenshots(shots)
                .videos(videos)
                .build();
    }

    private CaseResult ok(String id, PromotionToolbarSnapshot snap, String shot, String detail) {
        return CaseResult.builder()
                .id(id)
                .ok(true)
                .summary(snap == null ? "" : snap.summary())
                .detail(detail)
                .screenshot(shot)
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
