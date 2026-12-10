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
 * ISCCR-23944 Story 18+19+20 — legacy live, admin config compliance, UAT bypass.
 * Automation project only (HAC). No cag-hybris changes.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PromotionApprovalReq1820Service {

    private static final DateTimeFormatter RUN_ID = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Pattern COUPON_LINE = Pattern.compile("COUPON=([^;\\s]+);PK=(\\S+)");
    private static final Pattern NO_COUPON_LINE = Pattern.compile("NOCOUPON=([^;\\s]+);PK=(\\S+)");
    private static final Pattern LEGACY_CODE = Pattern.compile("CODE=([^;\\s]+)");
    private static final Pattern FORK_CODE = Pattern.compile("FORKCODE=([^;\\s]+)");
    private static final List<String> ORDER = List.of(
            "R18-01", "R18-02", "R18-03", "R18-04",
            "R19-01", "R19-02", "R19-03",
            "R20-01", "R20-02");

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
        String runId = "ISCCR-23944-REQ1820-" + RUN_ID.format(LocalDateTime.now());
        List<CaseResult> cases = new ArrayList<>();
        String couponCode = safe.getCouponPromoCode();
        String noCouponCode = safe.getNoCouponPromoCode();
        String legacyCode = first(safe.getResumeFrom() != null && safe.getResumeFrom().startsWith("HUBLEGACY")
                ? safe.getResumeFrom() : null);
        // Prefer couponPromoCode for resume of legacy when passed as coupon field empty — use dedicated via noCoupon for legacy? 
        // Store legacy in noCouponPromoCode when resuming if needed. For fresh runs seed both.
        boolean headless = true;
        try {
            if (safe.isSeedViaHac() && !StringUtils.hasText(couponCode)) {
                SeededPromos seeded = seedViaHac(env, url, safe, headless);
                couponCode = seeded.couponCode;
                noCouponCode = first(noCouponCode, seeded.noCouponCode);
            }
            emailScript(env, url, safe, headless, first(couponCode, "HUB"), "RESTORE_EMAILS");

            if (needLegacy(tests) && !StringUtils.hasText(legacyCode)) {
                // Allow resume: treat noCouponPromoCode starting with HUBLEGACY as legacy code.
                if (StringUtils.hasText(noCouponCode) && noCouponCode.startsWith("HUBLEGACY")) {
                    legacyCode = noCouponCode;
                } else {
                    String seeded = legacyScript(env, url, safe, headless, "", "LEGACY_SEED");
                    Matcher m = LEGACY_CODE.matcher(seeded);
                    if (!m.find()) {
                        throw new RuntimeException("Could not seed legacy live promo. HAC:\n" + seeded);
                    }
                    legacyCode = m.group(1);
                }
            }

            if (want(tests, "R18-01")) {
                String assertLive = legacyScript(env, url, safe, headless, legacyCode, "LEGACY_ASSERT");
                if (!assertLive.contains("LIVE=true")) {
                    throw new RuntimeException("R18-01: legacy live must stay published. HAC:\n" + assertLive);
                }
                cases.add(ok("R18-01", "legacyLive=" + legacyCode,
                        "AC18.1: existing live promotions remain live after deployment"));
            }

            String forkOut = "";
            if (want(tests, "R18-02") || want(tests, "R18-04")) {
                forkOut = legacyScript(env, url, safe, headless, legacyCode, "LEGACY_FORK");
            }

            if (want(tests, "R18-02")) {
                if (!forkOut.contains("OK=LEGACY_FORK") || !forkOut.contains("LIVE_STILL=true")) {
                    throw new RuntimeException("R18-02: live must stay published after edit. HAC:\n" + forkOut);
                }
                Matcher fork = FORK_CODE.matcher(forkOut);
                if (!fork.find() || !StringUtils.hasText(fork.group(1))) {
                    throw new RuntimeException("R18-02: edit must create new draft version. HAC:\n" + forkOut);
                }
                if (!forkOut.contains("FORK_STATUS=DRAFT")) {
                    throw new RuntimeException("R18-02: new version must enter approval as DRAFT. HAC:\n" + forkOut);
                }
                cases.add(ok("R18-02", "fork=" + fork.group(1),
                        "AC18.2: editing live promotion invokes new approval control (fork draft)"));
            }

            if (want(tests, "R18-03")) {
                // Fresh seeded coupon starts as DRAFT — must Submit, not direct Publish.
                String gate = legacyScript(env, url, safe, headless, couponCode, "DRAFT_GATE");
                if (!gate.contains("OK=DRAFT_GATE") || !gate.contains("NO_BYPASS=true")) {
                    throw new RuntimeException("R18-03: drafts cannot bypass workflow. HAC:\n" + gate);
                }
                cases.add(ok("R18-03", "submitOnly",
                        "AC18.3: existing/new drafts cannot bypass the approval workflow"));
            }

            if (want(tests, "R18-04")) {
                if (!forkOut.contains("LEGACY_EXEMPTION=") || !positive(forkOut, "LEGACY_EXEMPTION=")) {
                    throw new RuntimeException("R18-04: migration/exemption must be logged. HAC:\n" + forkOut);
                }
                if (!forkOut.contains("NEW_VERSION=") || !positive(forkOut, "NEW_VERSION=")) {
                    throw new RuntimeException("R18-04: new-version migration audit missing. HAC:\n" + forkOut);
                }
                cases.add(ok("R18-04", "exemption+newVersion",
                        "AC18.4: migration actions and approved exemptions are logged"));
            }

            if (want(tests, "R19-01") || want(tests, "R19-02") || want(tests, "R19-03")) {
                ensureApproved(env, url, safe, headless, couponCode);
            }

            String configOut = "";
            if (want(tests, "R19-01") || want(tests, "R19-02")) {
                configOut = legacyScript(env, url, safe, headless, couponCode, "CONFIG");
            }

            if (want(tests, "R19-01")) {
                if (!configOut.contains("MAKER_BLOCKED=true") || !configOut.contains("OWNER_BLOCKED=true")) {
                    throw new RuntimeException("R19-01: Maker/Owner must not change eligible approvers. HAC:\n" + configOut);
                }
                if (!configOut.contains("ADMIN_OK=true")) {
                    throw new RuntimeException("R19-01: admin must be able to maintain config. HAC:\n" + configOut);
                }
                cases.add(ok("R19-01", "adminOnly",
                        "AC19.1: only authorized administrators can add/remove eligible approvers"));
            }

            if (want(tests, "R19-02")) {
                if (!configOut.contains("LOGGED=true")) {
                    throw new RuntimeException("R19-02: configuration changes must be logged. HAC:\n" + configOut);
                }
                cases.add(ok("R19-02", "CONFIG_CHANGE",
                        "AC19.2: all configuration changes are logged"));
            }

            if (want(tests, "R19-03")) {
                String remove = legacyScript(env, url, safe, headless, couponCode, "CONFIG_REMOVE");
                if (!remove.contains("OK=CONFIG_REMOVE") || !remove.contains("HISTORY_INTACT=true")) {
                    throw new RuntimeException("R19-03: removing approver must not erase history. HAC:\n" + remove);
                }
                cases.add(ok("R19-03", "historyIntact",
                        "AC19.3: removing an approver does not erase historical records"));
            }

            if (want(tests, "R20-01") || want(tests, "R20-02")) {
                String bypass = legacyScript(env, url, safe, headless, couponCode, "UAT_BYPASS");
                if (want(tests, "R20-01")) {
                    if (!bypass.contains("OK=UAT_BYPASS") || !bypass.contains("GROUP_EXISTS=true")
                            || !bypass.contains("USER_EXISTS=true")) {
                        throw new RuntimeException("R20-01: UAT bypass role/user missing. HAC:\n" + bypass);
                    }
                    if (!bypass.contains("BYPASS_WORKS=true")) {
                        throw new RuntimeException("R20-01: bypass user must direct-publish without Submit. HAC:\n"
                                + bypass);
                    }
                    cases.add(ok("R20-01", "bypassPublish",
                            "Req20: UAT bypass user can create/publish without separate approver when flag enabled"));
                }
                if (want(tests, "R20-02")) {
                    if (!bypass.contains("PROD_SAFE_DEFAULT=true")) {
                        throw new RuntimeException("R20-02: local/prod must keep uat.bypass=false by default. HAC:\n"
                                + bypass);
                    }
                    cases.add(ok("R20-02", "prodFlagOff",
                            "Req20: production posture — bypass flag off; Maker/Owner replace Marketing_Promotion"));
                }
            }

            // Expose legacy code for resume via noCouponPromoCode when unused.
            if (StringUtils.hasText(legacyCode) && !StringUtils.hasText(noCouponCode)) {
                noCouponCode = legacyCode;
            } else if (StringUtils.hasText(legacyCode)) {
                // keep both; put legacy in run detail via coupon if needed — response has noCoupon
            }
        } catch (Exception ex) {
            log.warn("ISCCR-23944 Req 18/19/20 failed: {}", ex.getMessage());
            return PromotionApprovalReq1Response.builder()
                    .ok(false).env(env).backofficeUrl(url).runId(runId)
                    .makerUsername(makerUser).ownerUsername(ownerUser)
                    .couponPromoCode(couponCode)
                    .noCouponPromoCode(first(legacyCode, noCouponCode))
                    .error(ex.getMessage()).cases(cases).screenshots(List.of()).videos(List.of())
                    .build();
        }
        boolean ok = !cases.isEmpty() && cases.stream().allMatch(CaseResult::isOk);
        return PromotionApprovalReq1Response.builder()
                .ok(ok).env(env).backofficeUrl(url).runId(runId)
                .makerUsername(makerUser).ownerUsername(ownerUser)
                .couponPromoCode(couponCode)
                .noCouponPromoCode(first(legacyCode, noCouponCode))
                .cases(cases).screenshots(List.of()).videos(List.of())
                .build();
    }

    private boolean needLegacy(Set<String> tests) {
        return want(tests, "R18-01") || want(tests, "R18-02") || want(tests, "R18-04");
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
                throw new RuntimeException("Req1820: SUBMIT blocked. HAC:\n" + submit);
            }
        }
        emailScript(env, url, safe, headless, couponCode, "APPROVE");
        status = emailScript(env, url, safe, headless, couponCode, "STATUS");
        if (!status.contains("STATUS=APPROVED")) {
            emailScript(env, url, safe, headless, couponCode, "FORCE_APPROVE");
            status = emailScript(env, url, safe, headless, couponCode, "STATUS");
            if (!status.contains("STATUS=APPROVED")) {
                throw new RuntimeException("Req1820: could not reach APPROVED. HAC:\n" + status);
            }
        }
    }

    private boolean positive(String text, String key) {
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

    private String legacyScript(String env, String backofficeUrl, PromotionApprovalReq1Request request,
                                boolean headless, String code, String mode) {
        String template;
        try {
            template = new String(new ClassPathResource("hac/assert-promo-approval-legacy-config.groovy").getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new RuntimeException("Could not load assert-promo-approval-legacy-config.groovy", ex);
        }
        return runHac(env, backofficeUrl, request, headless,
                template.replace("__CODE__", code == null ? "" : code).replace("__MODE__", mode),
                "LC_" + mode);
    }

    private String runHac(String env, String backofficeUrl, PromotionApprovalReq1Request request,
                          boolean headless, String script, String mode) {
        String hacUrl = PromotionApprovalReq1Service.looksLikeLocalHybris(backofficeUrl)
                ? trimSlash(backofficeUrl).replace("/backoffice", "")
                : hacGroovyRunner.resolveHacUrl(env, null);
        String user = StringUtils.hasText(request.getHacUsername()) ? request.getHacUsername() : "admin";
        String password = StringUtils.hasText(request.getHacPassword()) ? request.getHacPassword() : "nimda";
        String modeKey = mode == null ? "" : mode.toUpperCase(Locale.ROOT);
        boolean commit = !(modeKey.equals("STATUS") || modeKey.equals("VERSIONS") || modeKey.equals("BODY")
                || modeKey.equals("LC_LEGACY_ASSERT") || modeKey.equals("LC_DRAFT_GATE")
                || modeKey.equals("LC_UAT_BYPASS"));
        // UAT_BYPASS mutates in-memory config + may save draft — commit true safer for draft save
        if (modeKey.equals("LC_UAT_BYPASS")) {
            commit = true;
        }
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
                && !t.toUpperCase(Locale.ROOT).startsWith("R18")
                && !t.toUpperCase(Locale.ROOT).startsWith("R19")
                && !t.toUpperCase(Locale.ROOT).startsWith("R20"));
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
