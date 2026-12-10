package com.automationhub.service;

import com.automationhub.config.CommerceProperties;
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
import org.springframework.core.io.ClassPathResource;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Video;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
public class PromotionApprovalReq1Service {

    private static final DateTimeFormatter RUN_ID = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Pattern COUPON_LINE = Pattern.compile("COUPON=([^;\\s]+);PK=(\\S+)");
    private static final Pattern NO_COUPON_LINE = Pattern.compile("NOCOUPON=([^;\\s]+);PK=(\\S+)");

    private final CommerceProperties commerceProperties;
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
        String url = resolveBackofficeUrl(env, safe.getBackofficeUrl());
        String makerUser = credentials.makerUser(safe.getMakerUsername());
        String makerPass = credentials.makerPassword(makerUser, safe.getMakerPassword());
        String ownerUser = credentials.ownerUser(safe.getOwnerUsername());
        String ownerPass = credentials.ownerPassword(ownerUser, safe.getOwnerPassword());
        if (!StringUtils.hasText(makerPass) || !StringUtils.hasText(ownerPass)) {
            throw new IllegalArgumentException(
                    "Maker/Owner passwords missing. Set UAT_BO_MAKER_PASSWORD / UAT_BO_OWNER_PASSWORD, "
                            + "or run-body makerPassword/ownerPassword. Local ImpEx uids emp.promo* use password=uid.");
        }
        Set<String> tests = tests(safe);
        String runId = "ISCCR-23944-REQ1-" + RUN_ID.format(LocalDateTime.now());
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
                if (!StringUtils.hasText(couponCode)) {
                    couponCode = seeded.couponCode;
                    couponPk = seeded.couponPk;
                }
                if (!StringUtils.hasText(noCouponCode)) {
                    noCouponCode = seeded.noCouponCode;
                    noCouponPk = seeded.noCouponPk;
                }
            }
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("HAC seed failed: {}", ex.getMessage());
            return result(false, env, url, runId, makerUser, ownerUser, couponCode, noCouponCode,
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
            BrowserContext makerCtx = browser.newContext(options);
            Page makerPage = makerCtx.newPage();
            makerPage.setDefaultTimeout(30_000);
            try {
                backofficeActions.open(makerPage, url);
                backofficeActions.login(makerPage, makerUser, makerPass);
                screenshot(makerPage, runId, "maker-explorer");
                if (tests.contains("T1")) {
                    if (!StringUtils.hasText(couponCode)) {
                        throw new RuntimeException("T1 needs a coupon promo. HAC seed failed or couponPromoCode is blank.");
                    }
                    PromotionToolbarSnapshot snap = openAndSnapshot(makerPage, couponCode, couponPk);
                    String shot = screenshot(makerPage, runId, "T1-maker-coupon");
                    shots.add(shot);
                    snap.expectMakerCoupon();
                    if (!promotionActions.editorLooksEditable(makerPage)) {
                        throw new RuntimeException("T1: Maker should be able to edit coupon promo content.");
                    }
                    cases.add(ok("T1", snap, shot, "Maker Marketing→Promotion Rules, coupon: Submit, editable, no Publish/Approve"));
                }
                if (tests.contains("T2")) {
                    if (!StringUtils.hasText(noCouponCode)) {
                        throw new RuntimeException("T2 needs a coupon-less promo.");
                    }
                    PromotionToolbarSnapshot snap = openAndSnapshot(makerPage, noCouponCode, noCouponPk);
                    String shot = screenshot(makerPage, runId, "T2-maker-no-coupon");
                    shots.add(shot);
                    snap.expectMakerCouponless();
                    cases.add(ok("T2", snap, shot, "Maker coupon-less: Publish visible, Submit hidden"));
                }
                if (tests.contains("T4")) {
                    if (!StringUtils.hasText(couponCode)) {
                        throw new RuntimeException("T4 needs the coupon promo from T1/seed.");
                    }
                    openAndSnapshot(makerPage, couponCode, couponPk);
                    if (safe.isSubmitForT4()) {
                        promotionActions.submitForApproval(makerPage);
                    }
                }
            } finally {
                saveVideo(makerPage, captureVideo, videoDir, videos, "maker.webm");
                makerCtx.close();
            }
            if (tests.contains("T4")) {
                BrowserContext ownerCtx = browser.newContext(options);
                Page ownerPage = ownerCtx.newPage();
                ownerPage.setDefaultTimeout(30_000);
                try {
                    backofficeActions.open(ownerPage, url);
                    backofficeActions.login(ownerPage, ownerUser, ownerPass);
                    PromotionToolbarSnapshot snap = openAndSnapshot(ownerPage, couponCode, couponPk);
                    String shot = screenshot(ownerPage, runId, "T4-owner-submitted");
                    shots.add(shot);
                    snap.expectOwnerSubmitted();
                    cases.add(ok("T4", snap, shot,
                            "Owner new session: Approve & publish + Reject, no Submit (Save is OOTB chrome)"));
                } finally {
                    saveVideo(ownerPage, captureVideo, videoDir, videos, "owner.webm");
                    ownerCtx.close();
                }
            }
            browser.close();
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("ISCCR-23944 Req 1 Playwright failed: {}", ex.getMessage());
            return result(false, env, url, runId, makerUser, ownerUser, couponCode, noCouponCode,
                    ex.getMessage(), cases, shots, videos);
        }
        return result(
                cases.stream().allMatch(CaseResult::isOk) && !cases.isEmpty(),
                env, url, runId, makerUser, ownerUser, couponCode, noCouponCode,
                null, cases, shots, videos);
    }

    public String resolveBackofficeUrl(String env, String override) {
        String key = env == null ? "local" : env.trim().toLowerCase(Locale.ROOT);
        boolean localHybris = "local".equals(key) || "localhost".equals(key);
        if (localHybris) {
            if (looksLikeLocalHybris(override)) {
                return trimSlash(override.trim());
            }
            try {
                CommerceProperties.Target target = commerceProperties.require(key);
                if (looksLikeLocalHybris(target.getBackofficeUrl())) {
                    return trimSlash(target.getBackofficeUrl());
                }
                if (looksLikeLocalHybris(target.getHostBase())) {
                    return trimSlash(target.getHostBase()) + "/backoffice";
                }
            } catch (RuntimeException ignored) {
                // fall through
            }
            return "https://localhost:9002/backoffice";
        }
        if (StringUtils.hasText(override)) {
            return trimSlash(override.trim());
        }
        try {
            CommerceProperties.Target target = commerceProperties.require(key);
            if (StringUtils.hasText(target.getBackofficeUrl())) {
                return trimSlash(target.getBackofficeUrl());
            }
        } catch (RuntimeException ignored) {
            // fall through
        }
        return trimSlash(uatProperties.getBackoffice().getUrl());
    }

    static boolean looksLikeLocalHybris(String url) {
        if (!StringUtils.hasText(url)) {
            return false;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        return lower.contains("localhost") || lower.contains("127.0.0.1") || lower.contains(":9002");
    }

    private PromotionToolbarSnapshot openAndSnapshot(Page page, String code, String pk) {
        promotionActions.openPromotion(page, code, pk);
        return promotionActions.toolbar(page);
    }

    private SeededPromos seedViaHac(String env, String backofficeUrl, PromotionApprovalReq1Request request, boolean headless) {
        String hacUrl = looksLikeLocalHybris(backofficeUrl)
                ? trimSlash(backofficeUrl).replace("/backoffice", "")
                : hacGroovyRunner.resolveHacUrl(env, null);
        String user = hacUser(env, backofficeUrl, request.getHacUsername());
        String password = hacPassword(env, backofficeUrl, user, request.getHacPassword());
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

    private String hacUser(String env, String backofficeUrl, String override) {
        if (StringUtils.hasText(override)) {
            return override.trim();
        }
        if (looksLikeLocalHybris(backofficeUrl) || "local".equals(env) || "localhost".equals(env)) {
            return "admin";
        }
        return credentials.hacUser(null);
    }

    private String hacPassword(String env, String backofficeUrl, String user, String override) {
        if (StringUtils.hasText(override)) {
            return override;
        }
        if ("admin".equals(user) && (looksLikeLocalHybris(backofficeUrl) || "local".equals(env))) {
            return "nimda";
        }
        return credentials.hacPassword(null);
    }

    private record SeededPromos(String couponCode, String couponPk, String noCouponCode, String noCouponPk) {
    }

    private String screenshot(Page page, String runId, String name) {
        return screenshotUtil.captureNamed(page, runId, name, false);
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
            String relative = dest.toString().replace('\\', '/');
            videos.add(relative);
        } catch (Exception ex) {
            log.warn("Could not save Req 1 video: {}", ex.getMessage());
        }
    }

    private PromotionApprovalReq1Response result(
            boolean ok,
            String env,
            String url,
            String runId,
            String makerUser,
            String ownerUser,
            String couponCode,
            String noCouponCode,
            String error,
            List<CaseResult> cases,
            List<String> shots,
            List<String> videos) {
        return PromotionApprovalReq1Response.builder()
                .ok(ok)
                .env(env)
                .backofficeUrl(url)
                .runId(runId)
                .makerUsername(makerUser)
                .ownerUsername(ownerUser)
                .couponPromoCode(couponCode)
                .noCouponPromoCode(noCouponCode)
                .error(error)
                .cases(cases)
                .screenshots(shots.stream().filter(StringUtils::hasText).toList())
                .videos(videos.stream().filter(StringUtils::hasText).toList())
                .build();
    }

    private CaseResult ok(String id, PromotionToolbarSnapshot snap, String shot, String detail) {
        return CaseResult.builder()
                .id(id)
                .ok(true)
                .summary(snap.summary())
                .detail(detail)
                .screenshot(shot)
                .build();
    }

    private Set<String> tests(PromotionApprovalReq1Request request) {
        LinkedHashSet<String> selected = new LinkedHashSet<>();
        List<String> raw = request.getTests();
        if (raw == null || raw.isEmpty()) {
            selected.add("T1");
            selected.add("T2");
            selected.add("T4");
            return selected;
        }
        for (String item : raw) {
            if (StringUtils.hasText(item)) {
                selected.add(item.trim().toUpperCase(Locale.ROOT));
            }
        }
        if (StringUtils.hasText(request.getResumeFrom())) {
            String resume = request.getResumeFrom().trim().toUpperCase(Locale.ROOT);
            List<String> order = List.of("T1", "T2", "T4");
            int start = order.indexOf(resume);
            if (start >= 0) {
                selected.removeIf(id -> order.indexOf(id) >= 0 && order.indexOf(id) < start);
            }
        }
        return selected;
    }

    private String trimSlash(String url) {
        if (!StringUtils.hasText(url)) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
