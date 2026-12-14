package com.automationhub.commerce.bcrs;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class BcrsPlpProductParser {

    private static final Pattern MP_PREFIX = Pattern.compile("BCRS_MP:([^\\s]*)");
    private static final Pattern SAP_PREFIX = Pattern.compile("BCRS_SAP:(.+)");
    private static final Pattern MP_NUMBER = Pattern.compile("(?i)(mp[0-9]{5,})");
    private static final Pattern PRODUCT_CODE = Pattern.compile("[A-Za-z0-9._-]{4,}");

    private BcrsPlpProductParser() {
    }

    public static int clampCount(Integer requested) {
        if (requested == null) {
            return 1;
        }
        return Math.min(25, Math.max(1, requested));
    }

    public static List<String> parseMpCodes(String groovyResult, int limit) {
        int max = clampCount(limit);
        if (!StringUtils.hasText(groovyResult)) {
            return List.of();
        }
        String payload = groovyResult;
        Matcher prefixed = MP_PREFIX.matcher(groovyResult);
        if (prefixed.find()) {
            payload = prefixed.group(1);
        }
        payload = payload.replace("\"", "").replace("'", "").trim();
        Set<String> codes = new LinkedHashSet<>();
        for (String raw : payload.split("[,;\\s]+")) {
            String token = raw.trim();
            if (!PRODUCT_CODE.matcher(token).matches()) {
                continue;
            }
            if ("true".equalsIgnoreCase(token) || "false".equalsIgnoreCase(token) || "null".equalsIgnoreCase(token)) {
                continue;
            }
            codes.add(token);
            if (codes.size() >= max) {
                break;
            }
        }
        return new ArrayList<>(codes);
    }

    /**
     * HAC groovy line {@code BCRS_SAP:mp|true|0.20|2|offerId;...} from SAP Offer rows.
     */
    public static List<BcrsSapOffer> parseSapOffers(String groovyResult, int limit) {
        int max = clampCount(limit);
        if (!StringUtils.hasText(groovyResult)) {
            return List.of();
        }
        List<BcrsSapOffer> offers = new ArrayList<>();
        Matcher prefixed = SAP_PREFIX.matcher(groovyResult);
        while (prefixed.find() && offers.size() < max) {
            String payload = prefixed.group(1).trim();
            for (String record : payload.split(";")) {
                BcrsSapOffer offer = parseSapRecord(record);
                if (offer == null) {
                    continue;
                }
                offers.add(offer);
                if (offers.size() >= max) {
                    break;
                }
            }
        }
        return offers;
    }

    private static BcrsSapOffer parseSapRecord(String record) {
        if (!StringUtils.hasText(record)) {
            return null;
        }
        String[] parts = record.split("\\|", -1);
        if (parts.length < 3) {
            return null;
        }
        String code = parts[0].trim();
        if (!PRODUCT_CODE.matcher(code).matches()
                || "true".equalsIgnoreCase(code)
                || "false".equalsIgnoreCase(code)) {
            return null;
        }
        String flag = parts[1].trim();
        boolean eligible = "true".equalsIgnoreCase(flag) || "1".equals(flag);
        Double amount = null;
        if (StringUtils.hasText(parts[2])) {
            try {
                amount = Double.parseDouble(parts[2].trim());
            } catch (NumberFormatException ignored) {
                amount = null;
            }
        }
        Integer containers = null;
        if (parts.length > 3 && StringUtils.hasText(parts[3])) {
            try {
                containers = Integer.parseInt(parts[3].trim().replaceAll("\\.0+$", ""));
            } catch (NumberFormatException ignored) {
                containers = null;
            }
        }
        String offerId = parts.length > 4 ? parts[4].trim() : "";
        return new BcrsSapOffer(code, eligible, amount, containers, offerId);
    }

    /**
     * UI/run MP field: prefer {@code mp12345} tokens (including pasted PDP URLs).
     */
    public static List<String> parseUserMpInput(String raw, int limit) {
        int max = clampCount(limit);
        if (!StringUtils.hasText(raw)) {
            return List.of();
        }
        Set<String> codes = new LinkedHashSet<>();
        Matcher mp = MP_NUMBER.matcher(raw);
        while (mp.find()) {
            codes.add(mp.group(1));
            if (codes.size() >= max) {
                return new ArrayList<>(codes);
            }
        }
        if (!codes.isEmpty()) {
            return new ArrayList<>(codes);
        }
        return parseMpCodes(raw, max);
    }

    public static String normalizeLocale(String locale) {
        if (locale != null && locale.toLowerCase(Locale.ROOT).startsWith("zh")) {
            return "zh";
        }
        return "en";
    }

    public static boolean eligibleFlagForProduct(JsonNode root, String productCode) {
        if (root == null || !StringUtils.hasText(productCode)) {
            return false;
        }
        JsonNode match = findProductNode(root, productCode);
        if (match != null) {
            return booleanFlag(match, "eligibleForBcrs") || booleanFlag(match, "bcrsEligible");
        }
        return false;
    }

    public static boolean productPresent(JsonNode root, String productCode) {
        return findProductNode(root, productCode) != null;
    }

    public static JsonNode productNode(JsonNode root, String productCode) {
        return findProductNode(root, productCode);
    }

    private static JsonNode findProductNode(JsonNode node, String productCode) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isObject()) {
            String code = text(node, "code");
            if (productCode.equalsIgnoreCase(code)) {
                return node;
            }
            if (node.has("products")) {
                JsonNode found = findProductNode(node.get("products"), productCode);
                if (found != null) {
                    return found;
                }
            }
            var fields = node.fields();
            while (fields.hasNext()) {
                JsonNode found = findProductNode(fields.next().getValue(), productCode);
                if (found != null) {
                    return found;
                }
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                JsonNode found = findProductNode(child, productCode);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static boolean booleanFlag(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return false;
        }
        if (value.isBoolean()) {
            return value.asBoolean();
        }
        String text = value.asText("").toLowerCase(Locale.ROOT);
        return "true".equals(text) || "1".equals(text) || "yes".equals(text);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? "" : value.asText("");
    }
}
