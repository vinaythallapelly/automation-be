package com.automationhub.service;

import com.automationhub.config.UatCredentialResolver;
import com.automationhub.config.UatProperties;
import com.automationhub.dto.PromotionApprovalReq1Request;
import com.automationhub.dto.PromotionApprovalReq1Response;
import com.automationhub.dto.PromotionApprovalReq1Response.CaseResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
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
 * ISCCR-23944 Story 14 — unpublish post-approval.
 * Automation project only (HAC). No cag-hybris changes.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PromotionApprovalReq14Service {

    private static final DateTimeFormatter RUN_ID = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Pattern COUPON_LINE = Pattern.compile("COUPON=([^;\\s]+);PK=(\\S+)");
    private static final Pattern NO_COUPON_LINE = Pattern.compile("NOCOUPON=([^;\\s]+);PK=(\\S+)");
    private static final Pattern FORK_CODE = Pattern.compile("FORKCODE=([^;\\s]+)");
    private static final List<String> ORDER = List.of("R14-01", "R14-02");

    private final PromotionApprovalReq1Service req1Service;
    private final UatProperties uatProperties;
    private final UatCredentialResolver credentials;
    private final HacGroovyRunner hacGroovyRunner;

    public PromotionApprovalReq1Response run(PromotionApprovalReq1Request request) {
        PromotionApprovalReq1Request safe = request == null ? new PromotionApprovalReq1Request() : request;
        String env = StringUtils.hasText(safe.getEnv()) ? safe.getEnv().trim().toLowerCase(Locale.ROOT) : "local";
        String url = req1Service.resolveBackofficeUrl(env, safe.getBackofficeUrl());
        String makerUser = credentials.makerUser(safe.getMakerUsername());
        String ownerUser = credentials.ownerUser(safe.getOwnerUsername());
        Set<String> tests = tests(safe);
        String runId = "ISCCR-23944-REQ14-" + RUN_ID.format(LocalDateTime.now());
        List<CaseResult> cases = new ArrayList<>();
        String couponCode = safe.getCouponPromoCode();
        String noCouponCode = safe.getNoCouponPromoCode();
        boolean headless = true; // HAC-only suite
        try {
            if (safe.isSeedViaHac() && !StringUtils.hasText(couponCode)) {
                SeededPromos seeded = seedViaHac(env, url, safe, headless);
                couponCode = seeded.couponCode;
                noCouponCode = first(noCouponCode, seeded.noCouponCode);
            }
            emailScript(env, url, safe, headless, couponCode, "RESTORE_EMAILS");
            emailScript(env, url, safe, headless, couponCode, "SUBMIT");
            emailScript(env, url, safe, headless, couponCode, "FORCE_APPROVE");

            if (want(tests, "R14-01")) {
                String before = emailScript(env, url, safe, headless, couponCode, "STATUS");
                if (!before.contains("STATUS=APPROVED")) {
                    throw new RuntimeException("R14-01 needs APPROVED promo. HAC:\n" + before);
                }
                String unpub = emailScript(env, url, safe, headless, couponCode, "UNPUBLISH");
                if (!unpub.contains("OK=UNPUBLISH")) {
                    throw new RuntimeException("R14-01: UNPUBLISH failed. HAC:\n" + unpub);
                }
                String after = emailScript(env, url, safe, headless, couponCode, "STATUS");
                if (!after.contains("RULESTATUS=UNPUBLISHED")
                        && !after.toLowerCase(Locale.ROOT).contains("unpublish")) {
                    throw new RuntimeException("R14-01: expected unpublished. HAC:\n" + after);
                }
                cases.add(ok("R14-01", "unpublished",
                        "AC14.1: Maker unpublish → unpublished instantly (HAC)"));
            }

            if (want(tests, "R14-02")) {
                String cur = emailScript(env, url, safe, headless, couponCode, "STATUS");
                if (cur.contains("RULESTATUS=PUBLISHED") || cur.contains("RULESTATUS=INACTIVE")) {
                    emailScript(env, url, safe, headless, couponCode, "UNPUBLISH");
                }
                String forkOut = emailScript(env, url, safe, headless, couponCode, "FORK");
                Matcher m = FORK_CODE.matcher(forkOut);
                if (!m.find()) {
                    throw new RuntimeException("R14-02: after unpublish, edit/fork must create new version. HAC:\n" + forkOut);
                }
                String forkCode = m.group(1);
                if (!StringUtils.hasText(forkCode) || forkCode.equals(couponCode)) {
                    throw new RuntimeException("R14-02: expected new version code. HAC:\n" + forkOut);
                }
                cases.add(ok("R14-02", "fork=" + forkCode,
                        "AC14.1: republish requires new-version edit flow (HAC FORK)"));
            }
        } catch (Exception ex) {
            log.warn("ISCCR-23944 Req 14 failed: {}", ex.getMessage());
            return PromotionApprovalReq1Response.builder()
                    .ok(false).env(env).backofficeUrl(url).runId(runId)
                    .makerUsername(makerUser).ownerUsername(ownerUser)
                    .couponPromoCode(couponCode).noCouponPromoCode(noCouponCode)
                    .error(ex.getMessage()).cases(cases).screenshots(List.of()).videos(List.of())
                    .build();
        }
        boolean ok = !cases.isEmpty() && cases.stream().allMatch(CaseResult::isOk);
        return PromotionApprovalReq1Response.builder()
                .ok(ok).env(env).backofficeUrl(url).runId(runId)
                .makerUsername(makerUser).ownerUsername(ownerUser)
                .couponPromoCode(couponCode).noCouponPromoCode(noCouponCode)
                .cases(cases).screenshots(List.of()).videos(List.of())
                .build();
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

    private boolean want(Set<String> tests, String id) {
        return tests.contains(id);
    }

    private Set<String> tests(PromotionApprovalReq1Request request) {
        LinkedHashSet<String> selected = new LinkedHashSet<>();
        List<String> raw = request.getTests();
        boolean otherDefaults = raw != null && raw.stream().allMatch(t -> t != null
                && !t.toUpperCase(Locale.ROOT).startsWith("R14"));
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

    private CaseResult ok(String id, String summary, String detail) {
        return CaseResult.builder().id(id).ok(true).summary(summary).detail(detail).screenshot("").build();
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
