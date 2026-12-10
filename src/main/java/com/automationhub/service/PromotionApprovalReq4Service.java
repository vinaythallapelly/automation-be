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

@Slf4j
@Service
@RequiredArgsConstructor
public class PromotionApprovalReq4Service {

    private static final DateTimeFormatter RUN_ID = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Pattern COUPON_LINE = Pattern.compile("COUPON=([^;\\s]+);PK=(\\S+)");
    private static final Pattern NO_COUPON_LINE = Pattern.compile("NOCOUPON=([^;\\s]+);PK=(\\S+)");
    private static final List<String> ORDER = List.of("R4-03", "R4-04", "R4-01", "R4-02");
    private static final String EXTRA = "emp.promoowner.cs";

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
        String runId = "ISCCR-23944-REQ4-" + RUN_ID.format(LocalDateTime.now());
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
            if (want(tests, "R4-03") || want(tests, "R4-04")) {
                BrowserContext ctx = browser.newContext(options);
                Page page = ctx.newPage();
                page.setDefaultTimeout(30_000);
                try {
                    backofficeActions.open(page, url);
                    backofficeActions.login(page, makerUser, makerPass);
                    promotionActions.openPromotion(page, couponCode, couponPk);
                    Locator dialog = promotionActions.submitDialog(page);
                    boolean readonly = promotionActions.submitOwnerComboReadonly(page, dialog);
                    List<String> owners = promotionActions.submitOwnerOptions(page, dialog);
                    String joined = String.join(" | ", owners);
                    String shot = shot(page, runId, "R4-submit-dropdown", shots);
                    if (want(tests, "R4-03")) {
                        if (!readonly) {
                            throw new RuntimeException("R4-03: Control Owner combobox must be readonly (no free-text). Items: " + joined);
                        }
                        if (!containsUid(owners, "emp.promoowner") || !containsUid(owners, "emp.promoowner2")) {
                            throw new RuntimeException("R4-03: MARKETING Maker must see emp.promoowner and emp.promoowner2. Items: " + joined);
                        }
                        if (containsUid(owners, "emp.promoowner.cs")) {
                            throw new RuntimeException("R4-03: Marketing Maker must not see CS owner. Items: " + joined);
                        }
                        cases.add(ok("R4-03", shot, "submit=" + owners.size(),
                                "Single-select Control Owners (your team); MARKETING pool; not CS"));
                    }
                    if (want(tests, "R4-04")) {
                        if (containsUid(owners, makerUser) || containsUid(owners, "emp.promomaker")) {
                            throw new RuntimeException("R4-04: Maker must be omitted from the dropdown. Items: " + joined);
                        }
                        cases.add(ok("R4-04", shot, "sod=hidden",
                                "Maker excluded from eligible dropdown (SoD), not shown disabled"));
                    }
                    promotionActions.closeSubmitDialog(page, dialog);
                } finally {
                    saveVideo(page, captureVideo, videoDir, videos, "maker-dropdown.webm");
                    ctx.close();
                }
            }
            if (want(tests, "R4-01") || want(tests, "R4-02")) {
                mutateEligible(env, url, safe, headless, "ADD", EXTRA);
                try {
                    if (want(tests, "R4-01")) {
                        List<String> owners = makerOwnerList(browser, options, url, makerUser, makerPass,
                                couponCode, couponPk, runId, "R4-01-added", shots);
                        String shot = shots.isEmpty() ? "" : shots.get(shots.size() - 1);
                        if (!containsUid(owners, EXTRA)) {
                            throw new RuntimeException("R4-01: after HAC add, dropdown must include " + EXTRA + ". Items: " + owners);
                        }
                        cases.add(ok("R4-01", shot, "added=" + EXTRA,
                                "AC4.1: Eligible Approvers add on PromotionApprovalConfig; Maker list updates"));
                    }
                    mutateEligible(env, url, safe, headless, "REMOVE", EXTRA);
                    if (want(tests, "R4-02")) {
                        List<String> owners = makerOwnerList(browser, options, url, makerUser, makerPass,
                                couponCode, couponPk, runId, "R4-02-removed", shots);
                        String shot = shots.isEmpty() ? "" : shots.get(shots.size() - 1);
                        if (containsUid(owners, EXTRA)) {
                            throw new RuntimeException("R4-02: after HAC remove, dropdown must not include " + EXTRA + ". Items: " + owners);
                        }
                        cases.add(ok("R4-02", shot, "removed=" + EXTRA,
                                "AC4.2: leaver removed from Eligible Approvers; Maker list updates"));
                    }
                } catch (RuntimeException ex) {
                    try {
                        mutateEligible(env, url, safe, headless, "REMOVE", EXTRA);
                    } catch (Exception ignored) {
                        // restore best-effort
                    }
                    throw ex;
                }
            }
            browser.close();
        } catch (Exception ex) {
            log.warn("ISCCR-23944 Req 4 failed: {}", ex.getMessage());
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

    private List<String> makerOwnerList(Browser browser, Browser.NewContextOptions options, String url,
                                        String makerUser, String makerPass, String couponCode, String couponPk,
                                        String runId, String shotName, List<String> shots) {
        BrowserContext ctx = browser.newContext(options);
        Page page = ctx.newPage();
        page.setDefaultTimeout(30_000);
        try {
            backofficeActions.open(page, url);
            backofficeActions.login(page, makerUser, makerPass);
            promotionActions.openPromotion(page, couponCode, couponPk);
            Locator dialog = promotionActions.submitDialog(page);
            List<String> owners = promotionActions.submitOwnerOptions(page, dialog);
            shot(page, runId, shotName, shots);
            promotionActions.closeSubmitDialog(page, dialog);
            return owners;
        } finally {
            ctx.close();
        }
    }

    private void mutateEligible(String env, String backofficeUrl, PromotionApprovalReq1Request request,
                                boolean headless, String action, String uid) {
        String template;
        try {
            template = new String(new ClassPathResource("hac/mutate-eligible-approvers.groovy").getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new RuntimeException("Could not load mutate-eligible-approvers.groovy", ex);
        }
        String script = template.replace("__UID__", uid).replace("__ACTION__", action).replace("__TEAM__", "MARKETING");
        String hacUrl = PromotionApprovalReq1Service.looksLikeLocalHybris(backofficeUrl)
                ? trimSlash(backofficeUrl).replace("/backoffice", "")
                : hacGroovyRunner.resolveHacUrl(env, null);
        String user = StringUtils.hasText(request.getHacUsername()) ? request.getHacUsername() : "admin";
        String password = StringUtils.hasText(request.getHacPassword()) ? request.getHacPassword() : "nimda";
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
        if (output == null || !output.contains("OK=" + action)) {
            throw new RuntimeException("HAC eligible-approver " + action + " failed:\n" + output);
        }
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

    private boolean containsUid(List<String> items, String uid) {
        String needle = uid.toLowerCase(Locale.ROOT);
        return items.stream().map(s -> s.toLowerCase(Locale.ROOT)).anyMatch(s -> s.contains(needle));
    }

    private boolean want(Set<String> tests, String id) {
        return tests.contains(id);
    }

    private Set<String> tests(PromotionApprovalReq1Request request) {
        LinkedHashSet<String> selected = new LinkedHashSet<>();
        List<String> raw = request.getTests();
        boolean otherDefaults = raw != null && raw.stream().allMatch(t -> t != null
                && (t.toUpperCase(Locale.ROOT).matches("T[124]") || t.toUpperCase(Locale.ROOT).startsWith("R2")));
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
            log.warn("Could not save Req 4 video: {}", ex.getMessage());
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
