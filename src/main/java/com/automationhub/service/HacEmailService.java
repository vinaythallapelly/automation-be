package com.automationhub.service;

import com.automationhub.dto.HacEmailRequest;
import com.automationhub.dto.HacEmailResponse;
import com.automationhub.dto.HacEmailTypeResponse;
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
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class HacEmailService {

    private static final Set<String> KNOWN = Set.of(
            "ABANDONED_CART", "BACK_IN_STOCK", "ORDER_CONFIRMATION", "SHIPPED", "BOARDING_PASS",
            "READY_FOR_COLLECTION", "LANDSIDE_REMINDER", "ORDER_CANCELLED", "MERCHANT_CANCELLED",
            "ORDER_REFUNDED", "ST_EXPIRES_SOON", "ST_FINAL_PRICE", "ST_ORDER_CONFIRMATION", "ALL"
    );

    private final HacGroovyRunner hacGroovyRunner;

    public List<HacEmailTypeResponse> types() {
        return List.of(
                type("ABANDONED_CART", "Abandoned cart", "CART_CODE", List.of("cartCode")),
                type("BACK_IN_STOCK", "Back in stock", "CART_CODE or ORDER_CODE, PRODUCT_CODE optional", List.of("cartCode", "orderCode", "productCode")),
                type("ORDER_CONFIRMATION", "Order confirmation", "ORDER_CODE", List.of("orderCode")),
                type("SHIPPED", "Shipped (home delivery)", "ORDER_CODE or CONSIGNMENT_CODE", List.of("orderCode", "consignmentCode")),
                type("BOARDING_PASS", "Boarding pass (HD traveller)", "ORDER_CODE or CONSIGNMENT_CODE", List.of("orderCode", "consignmentCode")),
                type("READY_FOR_COLLECTION", "Ready for collection", "ORDER_CODE or CONSIGNMENT_CODE", List.of("orderCode", "consignmentCode")),
                type("LANDSIDE_REMINDER", "Landside reminder", "ORDER_CODE or CONSIGNMENT_CODE (LANDSIDE)", List.of("orderCode", "consignmentCode")),
                type("ORDER_CANCELLED", "Order cancelled (SAP)", "ORDER_CODE or RETURN_CODE", List.of("orderCode", "returnCode")),
                type("MERCHANT_CANCELLED", "Merchant cancelled (Mirakl)", "ORDER_CODE or RETURN_CODE", List.of("orderCode", "returnCode")),
                type("ORDER_REFUNDED", "Order refunded", "ORDER_CODE or RETURN_CODE", List.of("orderCode", "returnCode")),
                type("ST_EXPIRES_SOON", "ShopTogether expires soon", "SHOP_TOGETHER_ID or CART_CODE", List.of("shopTogetherId", "cartCode")),
                type("ST_FINAL_PRICE", "ShopTogether final price", "SHOP_TOGETHER_ID or CART_CODE", List.of("shopTogetherId", "cartCode")),
                type("ST_ORDER_CONFIRMATION", "ShopTogether order confirmation", "ORDER_CODE", List.of("orderCode"))
        );
    }

    public HacEmailResponse preview(HacEmailRequest request) {
        List<String> emails = normalizeEmails(request.getEmails());
        validate(request, emails);
        String script = render(request, emails);
        return HacEmailResponse.builder()
                .ok(true)
                .env(env(request))
                .hacUrl(hacGroovyRunner.resolveHacUrl(env(request), request.getHacUrl()))
                .dryRun(request.isDryRun())
                .commit(request.isCommit())
                .emails(emails)
                .script(script)
                .build();
    }

    public HacEmailResponse run(HacEmailRequest request) {
        List<String> emails = normalizeEmails(request.getEmails());
        validate(request, emails);
        boolean dryRun = request.isDryRun();
        boolean commit = !dryRun;
        request.setCommit(commit);
        String script = render(request, emails);
        String hacUrl = hacGroovyRunner.resolveHacUrl(env(request), request.getHacUrl());
        int timeout = timeoutSeconds(request, emails);
        log.info("HAC email run env={} hac={} dryRun={} commit={} emails={} timeout={}s",
                env(request), hacUrl, dryRun, commit, emails, timeout);
        try {
            String output = hacGroovyRunner.execute(HacGroovyRunner.Run.builder()
                    .env(env(request))
                    .hacUrl(request.getHacUrl())
                    .username(request.getHacUsername())
                    .password(request.getHacPassword())
                    .script(script)
                    .commit(commit)
                    .headless(request.isHeadless())
                    .timeoutSeconds(timeout)
                    .build());
            return HacEmailResponse.builder()
                    .ok(true)
                    .env(env(request))
                    .hacUrl(hacUrl)
                    .dryRun(request.isDryRun())
                    .commit(request.isCommit())
                    .emails(emails)
                    .script(script)
                    .output(output)
                    .build();
        } catch (Exception ex) {
            log.error("HAC email run failed: {}", ex.getMessage(), ex);
            return HacEmailResponse.builder()
                    .ok(false)
                    .env(env(request))
                    .hacUrl(hacUrl)
                    .dryRun(request.isDryRun())
                    .commit(request.isCommit())
                    .emails(emails)
                    .script(script)
                    .error(ex.getMessage())
                    .build();
        }
    }

    private void validate(HacEmailRequest request, List<String> emails) {
        if (emails.isEmpty()) {
            throw new IllegalArgumentException("Select at least one email type.");
        }
        if (need(emails, "ABANDONED_CART") && blank(request.getCartCode())) {
            throw new IllegalArgumentException("ABANDONED_CART needs CART_CODE.");
        }
        if (need(emails, "BACK_IN_STOCK") && blank(request.getCartCode()) && blank(request.getOrderCode())) {
            throw new IllegalArgumentException("BACK_IN_STOCK needs CART_CODE or ORDER_CODE.");
        }
        if (need(emails, "ORDER_CONFIRMATION", "ST_ORDER_CONFIRMATION") && blank(request.getOrderCode())) {
            throw new IllegalArgumentException("This email needs ORDER_CODE.");
        }
        if (need(emails, "SHIPPED", "BOARDING_PASS", "READY_FOR_COLLECTION", "LANDSIDE_REMINDER")
                && blank(request.getOrderCode()) && blank(request.getConsignmentCode())) {
            throw new IllegalArgumentException("Collection / shipped emails need ORDER_CODE or CONSIGNMENT_CODE.");
        }
        if (need(emails, "ORDER_CANCELLED", "MERCHANT_CANCELLED", "ORDER_REFUNDED")
                && blank(request.getOrderCode()) && blank(request.getReturnCode())) {
            throw new IllegalArgumentException("Cancel / refund emails need ORDER_CODE or RETURN_CODE.");
        }
        if (need(emails, "ST_EXPIRES_SOON", "ST_FINAL_PRICE")
                && blank(request.getShopTogetherId()) && blank(request.getCartCode()) && blank(request.getOrderCode())) {
            throw new IllegalArgumentException("ShopTogether emails need SHOP_TOGETHER_ID or CART_CODE.");
        }
    }

    private String render(HacEmailRequest request, List<String> emails) {
        String template;
        try (var in = new ClassPathResource("hac/customer-emails.groovy").getInputStream()) {
            template = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new RuntimeException("Could not load hac/customer-emails.groovy", ex);
        }
        List<String> langs = request.getLangs() == null || request.getLangs().isEmpty()
                ? List.of("en", "zh")
                : request.getLangs().stream().map(this::safeToken).filter(StringUtils::hasText).toList();
        int wait = request.getWaitSeconds() < 1 ? 20 : Math.min(request.getWaitSeconds(), 120);
        String store = StringUtils.hasText(request.getBaseStoreUid()) ? request.getBaseStoreUid().trim() : "cag";
        return template
                .replace("__DRY_RUN__", String.valueOf(request.isDryRun()))
                .replace("__FORCE_ENABLE_EMAIL__", String.valueOf(request.isForceEnableEmail()))
                .replace("__RESTORE_NON_PROD_AFTER_SEND__", String.valueOf(request.isRestoreNonProdAfterSend()))
                .replace("__LANGS__", groovyList(langs))
                .replace("__EMAILS__", groovyList(emails))
                .replace("__ORDER_CODE__", groovyString(request.getOrderCode()))
                .replace("__CART_CODE__", groovyString(request.getCartCode()))
                .replace("__SHOP_TOGETHER_ID__", groovyString(request.getShopTogetherId()))
                .replace("__PRODUCT_CODE__", groovyString(request.getProductCode()))
                .replace("__CONSIGNMENT_CODE__", groovyString(request.getConsignmentCode()))
                .replace("__RETURN_CODE__", groovyString(request.getReturnCode()))
                .replace("__WAIT_SECONDS__", String.valueOf(wait))
                .replace("__BASE_STORE_UID__", groovyString(store));
    }

    private List<String> normalizeEmails(List<String> emails) {
        if (emails == null) {
            return List.of();
        }
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String raw : emails) {
            if (!StringUtils.hasText(raw)) {
                continue;
            }
            String key = raw.trim().toUpperCase(Locale.ROOT);
            if (!KNOWN.contains(key)) {
                throw new IllegalArgumentException("Unknown email type: " + raw);
            }
            out.add(key);
        }
        return new ArrayList<>(out);
    }

    private boolean need(List<String> emails, String... keys) {
        if (emails.contains("ALL")) {
            return true;
        }
        for (String key : keys) {
            if (emails.contains(key)) {
                return true;
            }
        }
        return false;
    }

    private int timeoutSeconds(HacEmailRequest request, List<String> emails) {
        int langs = request.getLangs() == null || request.getLangs().isEmpty() ? 2 : request.getLangs().size();
        int types = emails.contains("ALL") ? 13 : emails.size();
        int wait = request.getWaitSeconds() < 1 ? 20 : request.getWaitSeconds();
        int estimate = 45 + types * langs * Math.min(wait, 30);
        return Math.min(Math.max(estimate, 90), 300);
    }

    private String env(HacEmailRequest request) {
        String env = request.getEnv();
        if (!StringUtils.hasText(env)) {
            return "local";
        }
        return env.trim().toLowerCase(Locale.ROOT);
    }

    private HacEmailTypeResponse type(String id, String label, String needs, List<String> fields) {
        return HacEmailTypeResponse.builder().id(id).label(label).needs(needs).fields(fields).build();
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
        return value.trim()
                .replace("\\", "\\\\")
                .replace("\"", "\\\"");
    }

    private String safeToken(String value) {
        return value == null ? "" : value.trim().replaceAll("[^A-Za-z0-9_-]", "");
    }

    private boolean blank(String value) {
        return !StringUtils.hasText(value);
    }
}
