package com.automationhub.saputilities.promotions;

import com.automationhub.saputilities.files.HacDocumentService;
import com.automationhub.saputilities.files.HacFileOutputParser;
import com.automationhub.saputilities.hac.HacGroovyRunner;

import com.automationhub.saputilities.email.HacEmailTypeResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class HacPromoNotifyService {

    private static final Set<String> EMAILS = Set.of(
            "ISC_TRAVELLER_ORDER_CONFIRMATION",
            "ST_TRAVELLER_ORDER_CONFIRMATION",
            "ISC_NON_TRAVELLER_ORDER_CONFIRMATION",
            "ST_NON_TRAVELLER_ORDER_CONFIRMATION",
            "ISC_NOT_COLLECTED_BY_CUSTOMER_LANDSIDE",
            "ST_BUYER_ORDER_CONFIRMATION_EMAIL",
            "ST_FINAL_PRICE_EMAIL",
            "ISC_PROMOTION_COUPON_EMAIL",
            "ISC_ORDER_REFUNDED",
            "ALL"
    );

    private static final Set<String> DOCS = Set.of("ACK_SLIP", "INDIVIDUAL_PICK_SLIP", "ALL");

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final HacGroovyRunner hacGroovyRunner;
    private final HacFileOutputParser parser;
    private final HacDocumentService hacDocumentService;

    public List<HacEmailTypeResponse> emailTypes() {
        return List.of(
                type("ISC_TRAVELLER_ORDER_CONFIRMATION", "Traveller order confirmation",
                        "Traveller consignment, not ShopTogether",
                        "promo_applied, total_discount, isPromoApplied"),
                type("ST_TRAVELLER_ORDER_CONFIRMATION", "Traveller OC (ShopTogether shopper)",
                        "Traveller consignment + WeShop order",
                        "promo_applied, total_discount, isPromoApplied"),
                type("ISC_NON_TRAVELLER_ORDER_CONFIRMATION", "Non-traveller order confirmation",
                        "Non-traveller consignment, not ShopTogether",
                        "promo_applied, total_discount, isPromoApplied"),
                type("ST_NON_TRAVELLER_ORDER_CONFIRMATION", "Non-traveller OC (ShopTogether shopper)",
                        "Non-traveller consignment + WeShop order",
                        "promo_applied, total_discount, isPromoApplied"),
                type("ISC_NOT_COLLECTED_BY_CUSTOMER_LANDSIDE", "Landside order collection reminder",
                        "LANDSIDE consignment",
                        "promo_applied, total_discount, isPromoApplied"),
                type("ST_BUYER_ORDER_CONFIRMATION_EMAIL", "ShopTogether: Order Confirmation (buyer)",
                        "WeShop buyers on the order",
                        "promo_applied, total_discount, isPromoApplied"),
                type("ST_FINAL_PRICE_EMAIL", "ShopTogether: Final price is ready",
                        "ShopTogether list with buyers + cart",
                        "promoCode, orderPromoPrice, isPromoApplied"),
                type("ISC_PROMOTION_COUPON_EMAIL", "Promotion / return coupon issued",
                        "Order has an applied coupon code",
                        "Issued promo_code + description"),
                type("ISC_ORDER_REFUNDED", "Order refunded",
                        "Order has a ReturnRequest",
                        "promo_code when CR points refund as promo")
        );
    }

    public List<HacEmailTypeResponse> documentTypes() {
        return List.of(
                type("ACK_SLIP", "Customer acknowledgement slip",
                        "Any consignment",
                        "promoCode = first appliedCouponCodes + coupon name"),
                type("INDIVIDUAL_PICK_SLIP", "Individual pick slip",
                        "Consignment entry with miraklOrderId",
                        "promoCode (couponId) + promoDescription")
        );
    }

    public HacPromoNotifyResponse preview(HacPromoNotifyRequest request) {
        HacPromoNotifyRequest safe = request == null ? new HacPromoNotifyRequest() : request;
        List<String> emails = normalize(safe.getEmails(), EMAILS, "email");
        List<String> docs = normalize(safe.getDocuments(), DOCS, "document");
        validate(safe, emails, docs, false);
        String script = render(safe, emails, docs);
        return HacPromoNotifyResponse.builder()
                .ok(true)
                .env(env(safe))
                .hacUrl(hacGroovyRunner.resolveHacUrl(env(safe), safe.getHacUrl()))
                .dryRun(safe.isDryRun())
                .commit(safe.isCommit())
                .testerEmail(blankToEmpty(safe.getTesterEmail()))
                .orderCode(blankToEmpty(safe.getOrderCode()))
                .emails(emails)
                .documents(docs)
                .script(script)
                .files(List.of())
                .build();
    }

    public HacPromoNotifyResponse run(HacPromoNotifyRequest request) {
        HacPromoNotifyRequest safe = request == null ? new HacPromoNotifyRequest() : request;
        List<String> emails = normalize(safe.getEmails(), EMAILS, "email");
        List<String> docs = normalize(safe.getDocuments(), DOCS, "document");
        boolean dryRun = safe.isDryRun();
        validate(safe, emails, docs, !dryRun);
        safe.setCommit(!dryRun);
        String script = render(safe, emails, docs);
        String hacUrl = hacGroovyRunner.resolveHacUrl(env(safe), safe.getHacUrl());
        int timeout = timeoutSeconds(safe, emails, docs);
        try {
            String output = hacGroovyRunner.execute(HacGroovyRunner.Run.builder()
                    .env(env(safe))
                    .hacUrl(safe.getHacUrl())
                    .username(safe.getHacUsername())
                    .password(safe.getHacPassword())
                    .script(script)
                    .commit(safe.isCommit())
                    .headless(safe.isHeadless())
                    .timeoutSeconds(timeout)
                    .build());
            return HacPromoNotifyResponse.builder()
                    .ok(true)
                    .env(env(safe))
                    .hacUrl(hacUrl)
                    .dryRun(dryRun)
                    .commit(safe.isCommit())
                    .testerEmail(blankToEmpty(safe.getTesterEmail()))
                    .orderCode(pickedOrder(output, safe.getOrderCode()))
                    .emails(emails)
                    .documents(docs)
                    .script(script)
                    .output(output)
                    .files(parser.parse(output))
                    .build();
        } catch (Exception ex) {
            log.error("HAC promo-notify failed: {}", ex.getMessage(), ex);
            return HacPromoNotifyResponse.builder()
                    .ok(false)
                    .env(env(safe))
                    .hacUrl(hacUrl)
                    .dryRun(dryRun)
                    .commit(safe.isCommit())
                    .testerEmail(blankToEmpty(safe.getTesterEmail()))
                    .orderCode(blankToEmpty(safe.getOrderCode()))
                    .emails(emails)
                    .documents(docs)
                    .script(script)
                    .error(ex.getMessage())
                    .files(List.of())
                    .build();
        }
    }

    private void validate(HacPromoNotifyRequest request, List<String> emails, List<String> docs, boolean sending) {
        if (emails.isEmpty() && docs.isEmpty()) {
            throw new IllegalArgumentException("Select at least one promo email or slip.");
        }
        if (sending) {
            String email = blankToEmpty(request.getTesterEmail());
            if (!StringUtils.hasText(email)) {
                throw new IllegalArgumentException("Provide a tester email. Send never uses the shopper inbox.");
            }
            if (!EMAIL.matcher(email).matches()) {
                throw new IllegalArgumentException("Tester email looks invalid: " + email);
            }
        }
    }

    private String render(HacPromoNotifyRequest request, List<String> emails, List<String> docs) {
        String template;
        try (var in = new ClassPathResource("hac/promo-notify.groovy").getInputStream()) {
            template = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new RuntimeException("Could not load hac/promo-notify.groovy", ex);
        }
        List<String> langs = request.getLangs() == null || request.getLangs().isEmpty()
                ? List.of("en", "zh")
                : request.getLangs().stream().map(this::safeToken).filter(StringUtils::hasText).toList();
        int wait = request.getWaitSeconds() < 1 ? 20 : Math.min(request.getWaitSeconds(), 120);
        int scan = request.getOrderScan() < 20 ? 80 : Math.min(request.getOrderScan(), 300);
        String store = StringUtils.hasText(request.getBaseStoreUid()) ? request.getBaseStoreUid().trim() : "cag";
        boolean generate = request.isGeneratePdfs() && !request.isDryRun();
        return template
                .replace("__DRY_RUN__", String.valueOf(request.isDryRun()))
                .replace("__FORCE_ENABLE_EMAIL__", String.valueOf(request.isForceEnableEmail()))
                .replace("__RESTORE_NON_PROD_AFTER_SEND__", String.valueOf(request.isRestoreNonProdAfterSend()))
                .replace("__GENERATE_PDFS__", String.valueOf(generate))
                .replace("__PRESIGN__", String.valueOf(request.isPresign()))
                .replace("__LANGS__", groovyList(langs))
                .replace("__EMAILS__", groovyList(emails))
                .replace("__DOCUMENTS__", groovyList(docs))
                .replace("__ORDER_CODE__", groovyString(request.getOrderCode()))
                .replace("__OVERRIDE_EMAIL__", groovyString(request.getTesterEmail()))
                .replace("__ENV_FOLDER__", groovyString(envFolder(request)))
                .replace("__WAIT_SECONDS__", String.valueOf(wait))
                .replace("__BASE_STORE_UID__", groovyString(store))
                .replace("__ORDER_SCAN__", String.valueOf(scan));
    }

    private List<String> normalize(List<String> raw, Set<String> known, String label) {
        if (raw == null) {
            return List.of();
        }
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String value : raw) {
            if (!StringUtils.hasText(value)) {
                continue;
            }
            String key = value.trim().toUpperCase(Locale.ROOT).replace(' ', '_');
            if (!known.contains(key)) {
                throw new IllegalArgumentException("Unknown " + label + " type: " + value);
            }
            if ("ALL".equals(key)) {
                return List.of("ALL");
            }
            out.add(key);
        }
        return new ArrayList<>(out);
    }

    private int timeoutSeconds(HacPromoNotifyRequest request, List<String> emails, List<String> docs) {
        int langs = request.getLangs() == null || request.getLangs().isEmpty() ? 2 : request.getLangs().size();
        int types = emails.contains("ALL") ? 9 : emails.size();
        int slips = docs.contains("ALL") ? 2 : docs.size();
        int wait = request.getWaitSeconds() < 1 ? 20 : request.getWaitSeconds();
        int estimate = 60 + types * langs * Math.min(wait, 30) + slips * 40;
        if (!StringUtils.hasText(request.getOrderCode())) {
            estimate += 40;
        }
        return Math.min(Math.max(estimate, 120), 360);
    }

    private String envFolder(HacPromoNotifyRequest request) {
        if (StringUtils.hasText(request.getEnvFolder())) {
            return request.getEnvFolder().trim().toLowerCase(Locale.ROOT);
        }
        return hacDocumentService.envFolderFor(env(request));
    }

    private String env(HacPromoNotifyRequest request) {
        if (!StringUtils.hasText(request.getEnv())) {
            return "local";
        }
        return request.getEnv().trim().toLowerCase(Locale.ROOT);
    }

    private String pickedOrder(String output, String fallback) {
        if (StringUtils.hasText(output)) {
            int idx = output.indexOf("###ORDER_PICKED###");
            if (idx >= 0) {
                String line = output.substring(idx).split("\\R", 2)[0];
                int codeAt = line.indexOf("code=");
                if (codeAt >= 0) {
                    String rest = line.substring(codeAt + 5).trim();
                    int space = rest.indexOf(' ');
                    return space < 0 ? rest : rest.substring(0, space);
                }
            }
        }
        return blankToEmpty(fallback);
    }

    private HacEmailTypeResponse type(String id, String label, String needs, String populate) {
        return HacEmailTypeResponse.builder()
                .id(id)
                .label(label)
                .needs(needs)
                .populate(populate)
                .fields(List.of("orderCode", "testerEmail"))
                .build();
    }

    private String groovyList(List<String> values) {
        return values.stream()
                .map(value -> "\"" + groovyString(value) + "\"")
                .collect(Collectors.joining(", ", "[", "]"));
    }

    private String groovyString(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private String safeToken(String value) {
        return value == null ? "" : value.trim().replaceAll("[^A-Za-z0-9_-]", "");
    }

    private String blankToEmpty(String value) {
        return value == null ? "" : value.trim();
    }
}
