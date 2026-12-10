package com.automationhub.service;

import com.automationhub.dto.CreatePromotionRequest;
import com.automationhub.dto.CreatePromotionResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class CreatePromotionService {

    private static final Pattern OK = Pattern.compile("OK=([A-Z_]+)");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HacGroovyRunner hacGroovyRunner;

    public CreatePromotionResponse run(CreatePromotionRequest request) {
        CreatePromotionRequest safe = request == null ? new CreatePromotionRequest() : request;
        applyPromoType(safe);
        String mode = StringUtils.hasText(safe.getMode()) ? safe.getMode().trim().toUpperCase(Locale.ROOT) : "META";
        safe.setMode(mode);
        String env = StringUtils.hasText(safe.getEnv()) ? safe.getEnv().trim() : "local";
        String hacUrl = hacGroovyRunner.resolveHacUrl(env, safe.getHacUrl());
        try {
            String script = render(safe);
            String output = hacGroovyRunner.execute(HacGroovyRunner.Run.builder()
                    .env(env)
                    .hacUrl(safe.getHacUrl())
                    .username(safe.getHacUsername())
                    .password(safe.getHacPassword())
                    .script(script)
                    .commit(true)
                    .headless(safe.isHeadless())
                    .timeoutSeconds(180)
                    .build());
            return parse(env, hacUrl, mode, output);
        } catch (Exception ex) {
            log.error("Create promotion failed mode={}: {}", mode, ex.getMessage(), ex);
            return CreatePromotionResponse.builder()
                    .ok(false)
                    .env(env)
                    .hacUrl(hacUrl)
                    .mode(mode)
                    .error(ex.getMessage())
                    .build();
        }
    }

    /** Maps UI promo type to coupon/promo flags. Blank promoType keeps legacy withCoupon/couponMode. */
    private static void applyPromoType(CreatePromotionRequest safe) {
        if (!StringUtils.hasText(safe.getPromoType())) {
            return;
        }
        switch (safe.getPromoType().trim().toUpperCase(Locale.ROOT)) {
            case "COUPON_ONLY" -> {
                safe.setMode("CREATE_COUPON");
                if (safe.getCoupon() == null || safe.getCoupon().isEmpty()) {
                    safe.setCoupon(safe.getNewCoupon());
                }
            }
            case "COUPON_AND_PROMO" -> {
                safe.setWithCoupon(true);
                safe.setCouponMode("new");
            }
            case "PROMO_WITH_CODE" -> {
                safe.setWithCoupon(true);
                safe.setCouponMode("existing");
            }
            case "PROMO_CODELESS" -> {
                safe.setWithCoupon(false);
            }
            default -> {
                // unknown: leave legacy fields as sent
            }
        }
    }

    private String render(CreatePromotionRequest safe) throws Exception {
        String template = new String(new ClassPathResource("hac/create-promotion.groovy").getInputStream().readAllBytes(),
                StandardCharsets.UTF_8);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("mode", safe.getMode());
        payload.put("publish", safe.isPublish());
        payload.put("code", safe.getCode());
        payload.put("name", safe.getName());
        payload.put("description", safe.getDescription());
        payload.put("startDate", safe.getStartDate());
        payload.put("endDate", safe.getEndDate());
        payload.put("priority", safe.getPriority());
        payload.put("maxAllowedRuns", safe.getMaxAllowedRuns());
        payload.put("stackable", safe.getStackable());
        payload.put("specialPromo", safe.getSpecialPromo());
        payload.put("bannerApproved", safe.getBannerApproved());
        payload.put("promotionLink", safe.getPromotionLink());
        payload.put("linkName", safe.getLinkName());
        payload.put("createdBy", safe.getCreatedBy());
        payload.put("website", StringUtils.hasText(safe.getWebsite()) ? safe.getWebsite() : "cagPromoGroup");
        payload.put("withCoupon", safe.isWithCoupon());
        payload.put("couponMode", safe.getCouponMode());
        payload.put("existingCouponId", safe.getExistingCouponId());
        payload.put("newCoupon", safe.getNewCoupon() == null ? Map.of() : safe.getNewCoupon());
        payload.put("coupon", safe.getCoupon() == null ? Map.of() : safe.getCoupon());
        payload.put("templateCode", safe.getTemplateCode());
        payload.put("currency", StringUtils.hasText(safe.getCurrency()) ? safe.getCurrency() : "SGD");
        payload.put("params", safe.getParams() == null ? Map.of() : safe.getParams());
        payload.put("conditionIds", safe.getConditionIds() == null ? List.of() : safe.getConditionIds());
        payload.put("actionIds", safe.getActionIds() == null ? List.of() : safe.getActionIds());
        payload.put("actionPercent", safe.getActionPercent());
        payload.put("builderConditions", safe.getBuilderConditions() == null ? List.of() : safe.getBuilderConditions());
        payload.put("builderActions", safe.getBuilderActions() == null ? List.of() : safe.getBuilderActions());
        payload.put("groupACodes", CreatePromotionLabels.allCodes());
        String json = MAPPER.writeValueAsString(payload);
        // Keep groovy string literal safe (single-quoted block).
        String escaped = json.replace("\\", "\\\\").replace("'", "\\'");
        return template.replace("__PAYLOAD__", escaped);
    }

    @SuppressWarnings("unchecked")
    private CreatePromotionResponse parse(String env, String hacUrl, String mode, String output) {
        if (output != null && output.contains("ERROR=")) {
            return CreatePromotionResponse.builder()
                    .ok(false)
                    .env(env)
                    .hacUrl(hacUrl)
                    .mode(mode)
                    .output(output)
                    .error(extract(output, "ERROR="))
                    .build();
        }
        Matcher ok = OK.matcher(output == null ? "" : output);
        boolean success = ok.find();
        CreatePromotionResponse.CreatePromotionResponseBuilder b = CreatePromotionResponse.builder()
                .ok(success)
                .env(env)
                .hacUrl(hacUrl)
                .mode(mode)
                .output(output)
                .code(extract(output, "CODE="))
                .pk(extract(output, "PK="))
                .couponId(firstNonBlank(extract(output, "COUPON="), extract(output, "COUPONID=")))
                .result(extract(output, "RESULT="))
                .template(extract(output, "TEMPLATE="));

        try {
            String templatesJson = extractJson(output, "TEMPLATES=");
            if (templatesJson != null && templatesJson.startsWith("[")) {
                b.templates(groupAOnly(MAPPER.readValue(templatesJson, List.class)));
            }
            String conditionsJson = extractJson(output, "CONDITIONS=");
            if (conditionsJson != null && conditionsJson.startsWith("[")) {
                b.conditions(MAPPER.readValue(conditionsJson, List.class));
            }
            String actionsJson = extractJson(output, "ACTIONS=");
            if (actionsJson != null && actionsJson.startsWith("[")) {
                b.actions(MAPPER.readValue(actionsJson, List.class));
            }
            String couponsJson = extractJson(output, "COUPONS=");
            if (couponsJson != null && couponsJson.startsWith("[")) {
                b.coupons(MAPPER.readValue(couponsJson, List.class));
            }
        } catch (Exception ex) {
            log.warn("Parse create-promotion lists failed: {}", ex.getMessage());
        }
        if (!success) {
            b.error("Unexpected HAC output");
        }
        return b.build();
    }

    /** Keeps only templates mapped to a Group A label; adds groupALabel / groupAPriority; sorted by priority. */
    private static List<Map<String, Object>> groupAOnly(List<?> raw) {
        List<Map<String, Object>> out = new java.util.ArrayList<>();
        for (Object item : raw) {
            if (!(item instanceof Map<?, ?> source)) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            source.forEach((k, v) -> row.put(String.valueOf(k), v));
            Object code = row.get("code");
            Object hint = row.remove("labelHint");
            var entry = CreatePromotionLabels.find(code == null ? null : String.valueOf(code))
                    .or(() -> CreatePromotionLabels.fromHint(hint == null ? null : String.valueOf(hint)));
            if (entry.isPresent()) {
                row.put("groupALabel", entry.get().label());
                row.put("groupAPriority", entry.get().priority());
                out.add(row);
            }
        }
        out.sort(java.util.Comparator.comparingInt(r -> (Integer) r.get("groupAPriority")));
        return out;
    }

    private static String extract(String output, String key) {
        if (output == null) return "";
        int i = output.indexOf(key);
        if (i < 0) return "";
        int start = i + key.length();
        int end = start;
        while (end < output.length()) {
            char c = output.charAt(end);
            if (c == ';' || c == '\n' || c == '\r') break;
            end++;
        }
        return output.substring(start, end).trim();
    }

    private static String extractJson(String output, String key) {
        if (output == null) return null;
        int i = output.indexOf(key);
        if (i < 0) return null;
        int start = i + key.length();
        if (start >= output.length()) return null;
        char open = output.charAt(start);
        if (open != '[' && open != '{') {
            return extract(output, key);
        }
        char close = open == '[' ? ']' : '}';
        int depth = 0;
        for (int p = start; p < output.length(); p++) {
            char c = output.charAt(p);
            if (c == open) depth++;
            else if (c == close) {
                depth--;
                if (depth == 0) {
                    return output.substring(start, p + 1);
                }
            }
        }
        return null;
    }

    private static String firstNonBlank(String a, String b) {
        return StringUtils.hasText(a) ? a : (b == null ? "" : b);
    }
}
