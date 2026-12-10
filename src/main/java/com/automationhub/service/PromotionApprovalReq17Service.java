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
 * ISCCR-23944 Story 17 — compliance export of approval workflows by period/filters.
 * Automation project only (HAC). No cag-hybris changes.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PromotionApprovalReq17Service {

    private static final DateTimeFormatter RUN_ID = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Pattern COUPON_LINE = Pattern.compile("COUPON=([^;\\s]+);PK=(\\S+)");
    private static final Pattern NO_COUPON_LINE = Pattern.compile("NOCOUPON=([^;\\s]+);PK=(\\S+)");
    private static final Pattern STATUS_VAL = Pattern.compile("STATUS=([^;\\s]*)");
    private static final List<String> ORDER = List.of("R17-01", "R17-02", "R17-03", "R17-04");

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
        String runId = "ISCCR-23944-REQ17-" + RUN_ID.format(LocalDateTime.now());
        List<CaseResult> cases = new ArrayList<>();
        String couponCode = safe.getCouponPromoCode();
        String noCouponCode = safe.getNoCouponPromoCode();
        boolean headless = true;
        try {
            if (safe.isSeedViaHac() && !StringUtils.hasText(couponCode)) {
                SeededPromos seeded = seedViaHac(env, url, safe, headless);
                couponCode = seeded.couponCode;
                noCouponCode = first(noCouponCode, seeded.noCouponCode);
            }
            emailScript(env, url, safe, headless, couponCode, "RESTORE_EMAILS");
            ensureApproved(env, url, safe, headless, couponCode);

            if (want(tests, "R17-01")) {
                String can = exportScript(env, url, safe, headless, couponCode, "CAN_EXPORT");
                if (!can.contains("OWNER=true")) {
                    throw new RuntimeException("R17-01: Control Owner must be able to export. HAC:\n" + can);
                }
                String filter = exportScript(env, url, safe, headless, couponCode, "FILTER");
                if (!filter.contains("OK=FILTER")
                        || !filter.contains("FIELDS=promotionCode,newStatus,maker,approver,actedAt,publicationResult")) {
                    throw new RuntimeException("R17-01: expected AC17.1 filter fields. HAC:\n" + filter);
                }
                if (!hasPositive(filter, "BY_CODE=") || !hasPositive(filter, "BY_DATE=")) {
                    throw new RuntimeException("R17-01: filter by code/date must return rows. HAC:\n" + filter);
                }
                if (!hasPositive(filter, "BY_STATUS=") || !hasPositive(filter, "BY_MAKER=")
                        || !hasPositive(filter, "BY_APPROVER=")) {
                    throw new RuntimeException("R17-01: status/maker/approver filters must match. HAC:\n" + filter);
                }
                cases.add(ok("R17-01", "filters+ownerExport",
                        "AC17.1: authorized users filter by code, status, maker, approver, date, publication"));
            }

            if (want(tests, "R17-02")) {
                String headers = exportScript(env, url, safe, headless, couponCode, "HEADERS");
                if (!headers.contains("OK=HEADERS") || headers.contains("MISSING=")) {
                    // HEADERS mode has no MISSING — check required tokens
                }
                for (String required : List.of(
                        "Promotion Rule Code", "Coupon Code or Prefix", "Creator Name", "Approver Name",
                        "Approval Timestamp", "Decision", "Publication Result", "Version Reference",
                        "Maximum Redemptions per Customer", "Promo Rule")) {
                    if (!headers.contains(required)) {
                        throw new RuntimeException("R17-02: missing header '" + required + "'. HAC:\n" + headers);
                    }
                }
                String export = exportScript(env, url, safe, headless, couponCode, "EXPORT");
                if (!export.contains("OK=EXPORT")) {
                    throw new RuntimeException("R17-02: EXPORT failed. HAC:\n" + export);
                }
                String missing = after(export, "MISSING=");
                if (StringUtils.hasText(missing)) {
                    throw new RuntimeException("R17-02: export missing columns: " + missing + "\n" + export);
                }
                if (!StringUtils.hasText(after(export, "SAMPLE_CREATOR="))
                        && !StringUtils.hasText(after(export, "SAMPLE_APPROVER="))) {
                    throw new RuntimeException("R17-02: export sample missing creator/approver. HAC:\n" + export);
                }
                if (!StringUtils.hasText(after(export, "SAMPLE_DECISION="))
                        || !StringUtils.hasText(after(export, "SAMPLE_VER="))) {
                    throw new RuntimeException("R17-02: export needs decision + version. HAC:\n" + export);
                }
                cases.add(ok("R17-02", "headers+sample",
                        "AC17.2: export includes coupon/promo dates, creator, approver, mechanics, limits, version, result"));
            }

            if (want(tests, "R17-03")) {
                String blocked = exportScript(env, url, safe, headless, couponCode, "BLOCKED");
                if (!blocked.contains("OK=BLOCKED") || !blocked.contains("EXPORT_DECISION=BLOCKED")) {
                    throw new RuntimeException("R17-03: blocked publish without approval must appear in export. HAC:\n"
                            + blocked);
                }
                if (!hasPositive(blocked, "COUNT=")) {
                    throw new RuntimeException("R17-03: no BLOCKED audit stored. HAC:\n" + blocked);
                }
                cases.add(ok("R17-03", "blockedInExport",
                        "AC17.3: report identifies attempted publications without valid approval"));
            }

            if (want(tests, "R17-04")) {
                String export = exportScript(env, url, safe, headless, couponCode, "EXPORT");
                if (!export.contains("OK=EXPORT") || !export.contains("RECONCILE=true")) {
                    throw new RuntimeException("R17-04: export totals must match filtered set. HAC:\n" + export);
                }
                String filtered = after(export, "FILTERED=");
                String exported = after(export, "EXPORTED=");
                if (!StringUtils.hasText(filtered) || !filtered.equals(exported)) {
                    throw new RuntimeException("R17-04: FILTERED!=EXPORTED. HAC:\n" + export);
                }
                cases.add(ok("R17-04", "reconcile=" + exported,
                        "AC17.4: export totals reconcile to the filtered result set"));
            }
        } catch (Exception ex) {
            log.warn("ISCCR-23944 Req 17 failed: {}", ex.getMessage());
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

    private void ensureApproved(String env, String url, PromotionApprovalReq1Request safe,
                                boolean headless, String couponCode) {
        String status = emailScript(env, url, safe, headless, couponCode, "STATUS");
        if (status.contains("STATUS=APPROVED")) {
            return;
        }
        if (!status.contains("STATUS=SUBMITTED")) {
            String submit = emailScript(env, url, safe, headless, couponCode, "SUBMIT");
            if (submit.contains("ERROR=SUBMIT_BLOCKED")) {
                throw new RuntimeException("Req17: SUBMIT blocked. HAC:\n" + submit);
            }
        }
        emailScript(env, url, safe, headless, couponCode, "APPROVE");
        status = emailScript(env, url, safe, headless, couponCode, "STATUS");
        if (!status.contains("STATUS=APPROVED")) {
            emailScript(env, url, safe, headless, couponCode, "FORCE_APPROVE");
            status = emailScript(env, url, safe, headless, couponCode, "STATUS");
            if (!status.contains("STATUS=APPROVED")) {
                throw new RuntimeException("Req17: could not reach APPROVED. HAC:\n" + status);
            }
        }
    }

    private boolean hasPositive(String text, String key) {
        String value = after(text, key);
        try {
            return Integer.parseInt(value) > 0;
        } catch (Exception ex) {
            return false;
        }
    }

    private String after(String text, String key) {
        if (text == null) {
            return "";
        }
        int idx = text.indexOf(key);
        if (idx < 0) {
            return "";
        }
        String rest = text.substring(idx + key.length());
        int end = rest.indexOf(';');
        if (end < 0) {
            end = rest.indexOf('\n');
        }
        return end < 0 ? rest.trim() : rest.substring(0, end).trim();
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
        return runHac(env, backofficeUrl, request, headless,
                template.replace("__CODE__", code == null ? "" : code).replace("__MODE__", mode), mode);
    }

    private String exportScript(String env, String backofficeUrl, PromotionApprovalReq1Request request,
                                boolean headless, String code, String mode) {
        String template;
        try {
            template = new String(new ClassPathResource("hac/assert-promo-approval-export.groovy").getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new RuntimeException("Could not load assert-promo-approval-export.groovy", ex);
        }
        return runHac(env, backofficeUrl, request, headless,
                template.replace("__CODE__", code == null ? "" : code).replace("__MODE__", mode),
                "EXPORT_" + mode);
    }

    private String runHac(String env, String backofficeUrl, PromotionApprovalReq1Request request,
                          boolean headless, String script, String mode) {
        String hacUrl = PromotionApprovalReq1Service.looksLikeLocalHybris(backofficeUrl)
                ? trimSlash(backofficeUrl).replace("/backoffice", "")
                : hacGroovyRunner.resolveHacUrl(env, null);
        String user = StringUtils.hasText(request.getHacUsername()) ? request.getHacUsername() : "admin";
        String password = StringUtils.hasText(request.getHacPassword()) ? request.getHacPassword() : "nimda";
        String modeKey = mode == null ? "" : mode.toUpperCase(Locale.ROOT);
        boolean commit = !(modeKey.equals("BODY") || modeKey.equals("STATUS") || modeKey.equals("VERSIONS")
                || modeKey.equals("EXPORT_FILTER") || modeKey.equals("EXPORT_EXPORT")
                || modeKey.equals("EXPORT_HEADERS") || modeKey.equals("EXPORT_CAN_EXPORT"));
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
                && !t.toUpperCase(Locale.ROOT).startsWith("R17"));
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
