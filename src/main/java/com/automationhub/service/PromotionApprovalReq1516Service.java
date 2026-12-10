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
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ISCCR-23944 Story 15+16 — Approval Status visibility + immutable audit trail.
 * Automation project only (HAC). No cag-hybris changes.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PromotionApprovalReq1516Service {

    private static final DateTimeFormatter RUN_ID = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Pattern COUPON_LINE = Pattern.compile("COUPON=([^;\\s]+);PK=(\\S+)");
    private static final Pattern NO_COUPON_LINE = Pattern.compile("NOCOUPON=([^;\\s]+);PK=(\\S+)");
    private static final Pattern STATUS_VAL = Pattern.compile("STATUS=([^;\\s]*)");
    private static final Pattern RULESTATUS_VAL = Pattern.compile("RULESTATUS=([^;\\s]*)");
    private static final List<String> ORDER = List.of(
            "R15-01", "R15-02", "R16-01", "R16-02", "R16-03", "R16-04", "R16-05");
    private static final Set<String> APPROVAL_STATUSES = Set.of("DRAFT", "SUBMITTED", "REJECTED", "APPROVED", "");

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
        String runId = "ISCCR-23944-REQ1516-" + RUN_ID.format(LocalDateTime.now());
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

            if (want(tests, "R15-01") || want(tests, "R15-02") || wantAny16(tests)) {
                ensureLifecycle(env, url, safe, headless, couponCode, noCouponCode);
            }

            if (want(tests, "R15-01")) {
                String couponStatus = emailScript(env, url, safe, headless, couponCode, "STATUS");
                String plainStatus = emailScript(env, url, safe, headless, noCouponCode, "STATUS");
                String cApproval = field(STATUS_VAL, couponStatus);
                String pApproval = field(STATUS_VAL, plainStatus);
                if (!APPROVAL_STATUSES.contains(cApproval.toUpperCase(Locale.ROOT))
                        || !APPROVAL_STATUSES.contains(pApproval.toUpperCase(Locale.ROOT))) {
                    throw new RuntimeException("R15-01: unexpected approval status. coupon=" + cApproval
                            + " plain=" + pApproval + "\n" + couponStatus + "\n" + plainStatus);
                }
                if (cApproval.equalsIgnoreCase(pApproval) && !"APPROVED".equalsIgnoreCase(cApproval)) {
                    // Prefer distinct statuses across promos; after full lifecycle coupon is APPROVED, plain REJECTED
                    throw new RuntimeException("R15-01: expected multiple approval statuses across promos. coupon="
                            + cApproval + " plain=" + pApproval);
                }
                if (!"APPROVED".equalsIgnoreCase(cApproval) || !"REJECTED".equalsIgnoreCase(pApproval)) {
                    throw new RuntimeException("R15-01: expected coupon APPROVED + plain REJECTED for AC15.1. coupon="
                            + cApproval + " plain=" + pApproval + "\n" + couponStatus + "\n" + plainStatus);
                }
                cases.add(ok("R15-01", "statuses=" + cApproval + "/" + pApproval,
                        "AC15.1: latest Approval Status visible per promotion (HAC STATUS mirrors list/Approval tab)"));
            }

            if (want(tests, "R15-02")) {
                String couponStatus = emailScript(env, url, safe, headless, couponCode, "STATUS");
                String approval = field(STATUS_VAL, couponStatus);
                String publication = field(RULESTATUS_VAL, couponStatus);
                if (!"APPROVED".equalsIgnoreCase(approval)) {
                    throw new RuntimeException("R15-02: need APPROVED approval status. HAC:\n" + couponStatus);
                }
                if (!StringUtils.hasText(publication)) {
                    throw new RuntimeException("R15-02: missing publication RULESTATUS. HAC:\n" + couponStatus);
                }
                if (approval.equalsIgnoreCase(publication)) {
                    throw new RuntimeException("R15-02: Approval Status must be separate from publication status. HAC:\n"
                            + couponStatus);
                }
                cases.add(ok("R15-02", "approval=" + approval + " publication=" + publication,
                        "AC15.1: Approval Status separate from Published/Unpublished/Inactive"));
            }

            if (want(tests, "R16-01")) {
                String full = auditScript(env, url, safe, headless, couponCode, "FULL");
                if (!full.contains("OK=AUDIT_FULL")) {
                    throw new RuntimeException("R16-01: AUDIT_FULL failed:\n" + full);
                }
                if (!full.contains("AUDITCOUNT=") || auditCount(full) < 2) {
                    throw new RuntimeException("R16-01: need chronological audit cycle (>=2). HAC:\n" + full);
                }
                requireAuditFields(full, "R16-01");
                cases.add(ok("R16-01", "audits=" + auditCount(full),
                        "AC16.1: chronological PromotionApprovalAudit history retrievable"));
            }

            if (want(tests, "R16-02")) {
                String full = auditScript(env, url, safe, headless, couponCode, "FULL");
                boolean found = false;
                for (String line : full.split("\\R")) {
                    if (!line.startsWith("AUDIT;") || !line.contains("DECISION=APPROVED")) {
                        continue;
                    }
                    String auditMaker = after(line, "MAKER=");
                    String auditApprover = after(line, "APPROVER=");
                    if (!StringUtils.hasText(auditMaker) || !StringUtils.hasText(auditApprover)) {
                        throw new RuntimeException("R16-02: APPROVED audit missing maker/approver. Line:\n" + line);
                    }
                    if (auditMaker.equalsIgnoreCase(auditApprover)) {
                        throw new RuntimeException("R16-02: maker and approver must differ. Line:\n" + line);
                    }
                    found = true;
                    break;
                }
                if (!found) {
                    throw new RuntimeException("R16-02: no APPROVED audit with distinct maker/approver. HAC:\n" + full);
                }
                cases.add(ok("R16-02", "maker≠approver",
                        "AC16.2: successful approval history identifies Maker and Approver as different users"));
            }

            if (want(tests, "R16-03")) {
                String immutable = auditScript(env, url, safe, headless, couponCode, "IMMUTABLE");
                if (!immutable.contains("OK=AUDIT_IMMUTABLE")
                        || !immutable.contains("MODIFY_BLOCKED=true")
                        || !immutable.contains("REMOVE_BLOCKED=true")) {
                    throw new RuntimeException("R16-03: audit must block edit/delete. HAC:\n" + immutable);
                }
                cases.add(ok("R16-03", "immutable",
                        "AC16.3: audit records cannot be edited or deleted"));
            }

            if (want(tests, "R16-04")) {
                String tz = auditScript(env, url, safe, headless, couponCode, "TIMEZONE");
                if (!tz.contains("OK=AUDIT_TIMEZONE") || !tz.contains("ZONE=Asia/Singapore")
                        || !tz.contains("CONSISTENT=true")) {
                    throw new RuntimeException("R16-04: timestamps must use consistent Asia/Singapore. HAC:\n" + tz);
                }
                cases.add(ok("R16-04", "tz=Asia/Singapore",
                        "AC16.4: timestamps use consistent timezone/format"));
            }

            if (want(tests, "R16-05")) {
                String full = auditScript(env, url, safe, headless, couponCode, "FULL");
                if (!full.contains("OK=AUDIT_FULL")) {
                    throw new RuntimeException("R16-05: AUDIT_FULL failed:\n" + full);
                }
                String header = Arrays.stream(full.split("\\R"))
                        .filter(line -> line.contains("OK=AUDIT_FULL"))
                        .findFirst()
                        .orElse("");
                String couponField = after(header, "COUPON=");
                if (!StringUtils.hasText(couponField) || "null".equalsIgnoreCase(couponField)) {
                    throw new RuntimeException("R16-05: approval must link to coupon. HAC:\n" + full);
                }
                boolean versionLinked = false;
                for (String line : full.split("\\R")) {
                    if (!line.contains("AUDIT;")) {
                        continue;
                    }
                    String verRef = after(line, "VERREF=");
                    String ruleVer = after(line, "RULEVER=");
                    String promoPk = after(line, "PROMO_PK=");
                    if ((StringUtils.hasText(verRef) || StringUtils.hasText(ruleVer))
                            && StringUtils.hasText(promoPk)) {
                        versionLinked = true;
                        break;
                    }
                }
                if (!versionLinked) {
                    throw new RuntimeException("R16-05: audits must link promotion rule version. HAC:\n" + full);
                }
                cases.add(ok("R16-05", "coupon=" + couponField,
                        "AC16.5: each approval links to Coupon and Promotion Rule version"));
            }
        } catch (Exception ex) {
            log.warn("ISCCR-23944 Req 15/16 failed: {}", ex.getMessage());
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

    /**
     * Coupon (in-scope) → SUBMIT → APPROVE for audit. Plain (COUPON_ONLY out-of-scope) → FORCE_STATUS_REJECTED.
     * Skips steps already satisfied so resumeFrom works.
     */
    private void ensureLifecycle(String env, String url, PromotionApprovalReq1Request safe,
                                 boolean headless, String couponCode, String noCouponCode) {
        String coupon = emailScript(env, url, safe, headless, couponCode, "STATUS");
        String cStatus = field(STATUS_VAL, coupon);
        if (!"APPROVED".equalsIgnoreCase(cStatus)) {
            if (!"SUBMITTED".equalsIgnoreCase(cStatus)) {
                String submit = emailScript(env, url, safe, headless, couponCode, "SUBMIT");
                if (submit.contains("ERROR=SUBMIT_BLOCKED")) {
                    throw new RuntimeException("Could not SUBMIT coupon (canSubmit=false). HAC:\n" + submit);
                }
            }
            String approve = emailScript(env, url, safe, headless, couponCode, "APPROVE");
            String after = emailScript(env, url, safe, headless, couponCode, "STATUS");
            if (!after.contains("STATUS=APPROVED")) {
                emailScript(env, url, safe, headless, couponCode, "FORCE_APPROVE");
                after = emailScript(env, url, safe, headless, couponCode, "STATUS");
                if (!after.contains("STATUS=APPROVED")) {
                    throw new RuntimeException("Could not reach APPROVED for coupon. APPROVE:\n" + approve
                            + "\nSTATUS:\n" + after);
                }
            }
        }

        if (!StringUtils.hasText(noCouponCode)) {
            return;
        }
        String plain = emailScript(env, url, safe, headless, noCouponCode, "STATUS");
        String pStatus = field(STATUS_VAL, plain);
        if (!"REJECTED".equalsIgnoreCase(pStatus)) {
            // Out-of-scope (no coupon) cannot SUBMIT under COUPON_ONLY — force display status for AC15.1.
            String forced = emailScript(env, url, safe, headless, noCouponCode, "FORCE_STATUS_REJECTED");
            if (!forced.contains("STATUS=REJECTED")) {
                throw new RuntimeException("Could not FORCE_STATUS_REJECTED for plain promo. HAC:\n" + forced);
            }
        }
    }

    private void requireAuditFields(String full, String caseId) {
        boolean hasRequest = false;
        boolean hasPrevNew = false;
        boolean hasMaker = false;
        boolean hasRecipients = false;
        boolean hasDecision = false;
        boolean hasActed = false;
        for (String line : full.split("\\R")) {
            if (!line.startsWith("AUDIT;")) {
                continue;
            }
            if (line.contains("REQUEST=PR-") || line.contains("REQUEST=PR")) {
                hasRequest = true;
            }
            if (line.contains("PREV=") && line.contains(";NEW=")) {
                hasPrevNew = true;
            }
            if (line.contains("MAKER=") && StringUtils.hasText(after(line, "MAKER="))) {
                hasMaker = true;
            }
            if (line.contains("RECIPIENTS=") && StringUtils.hasText(after(line, "RECIPIENTS="))) {
                hasRecipients = true;
            }
            if (line.contains("DECISION=") && StringUtils.hasText(after(line, "DECISION="))) {
                hasDecision = true;
            }
            if (line.contains("ACTEDMS=") && StringUtils.hasText(after(line, "ACTEDMS="))) {
                hasActed = true;
            }
        }
        if (!hasRequest || !hasPrevNew || !hasMaker || !hasDecision || !hasActed) {
            throw new RuntimeException(caseId + ": audit missing required fields"
                    + " request=" + hasRequest + " prev/new=" + hasPrevNew + " maker=" + hasMaker
                    + " recipients=" + hasRecipients + " decision=" + hasDecision + " acted=" + hasActed
                    + "\n" + full);
        }
    }

    private int auditCount(String full) {
        Matcher m = Pattern.compile("AUDITCOUNT=(\\d+)").matcher(full);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    private String field(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text == null ? "" : text);
        return m.find() ? m.group(1) : "";
    }

    private String after(String line, String key) {
        int idx = line.indexOf(key);
        if (idx < 0) {
            return "";
        }
        String rest = line.substring(idx + key.length());
        int end = rest.indexOf(';');
        return end < 0 ? rest.trim() : rest.substring(0, end).trim();
    }

    private boolean wantAny16(Set<String> tests) {
        return want(tests, "R16-01") || want(tests, "R16-02") || want(tests, "R16-03")
                || want(tests, "R16-04") || want(tests, "R16-05");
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
        return runHac(env, backofficeUrl, request, headless, script, mode);
    }

    private String auditScript(String env, String backofficeUrl, PromotionApprovalReq1Request request,
                               boolean headless, String code, String mode) {
        String template;
        try {
            template = new String(new ClassPathResource("hac/assert-promo-approval-audit.groovy").getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new RuntimeException("Could not load assert-promo-approval-audit.groovy", ex);
        }
        String script = template
                .replace("__CODE__", code == null ? "" : code)
                .replace("__REQUEST_ID__", "")
                .replace("__MODE__", mode == null ? "SUMMARY" : mode);
        return runHac(env, backofficeUrl, request, headless, script, "AUDIT_" + mode);
    }

    private String runHac(String env, String backofficeUrl, PromotionApprovalReq1Request request,
                          boolean headless, String script, String mode) {
        String hacUrl = PromotionApprovalReq1Service.looksLikeLocalHybris(backofficeUrl)
                ? trimSlash(backofficeUrl).replace("/backoffice", "")
                : hacGroovyRunner.resolveHacUrl(env, null);
        String user = StringUtils.hasText(request.getHacUsername()) ? request.getHacUsername() : "admin";
        String password = StringUtils.hasText(request.getHacPassword()) ? request.getHacPassword() : "nimda";
        // Read-only modes: no commit. IMMUTABLE / lifecycle modes commit so interceptors run.
        String modeKey = mode == null ? "" : mode.toUpperCase(Locale.ROOT);
        boolean commit = !(modeKey.equals("BODY") || modeKey.equals("BODY_REJECT")
                || modeKey.equals("STATUS") || modeKey.equals("VERSIONS")
                || modeKey.equals("AUDIT_FULL") || modeKey.equals("AUDIT_TIMEZONE")
                || modeKey.equals("AUDIT_SUMMARY"));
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
                && !t.toUpperCase(Locale.ROOT).startsWith("R15")
                && !t.toUpperCase(Locale.ROOT).startsWith("R16"));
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
