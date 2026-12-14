package com.automationhub.commerce.bcrs;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * Storefront search fires several {@code search.json} calls for one MP.
 * Only the product-results call with {@code query=&lt;mp&gt;::...} is used for BCRS.
 */
public final class BcrsPlpSearchJson {

    private BcrsPlpSearchJson() {
    }

    public static boolean isProductResultsUrl(String url, String productCode) {
        if (!StringUtils.hasText(url) || !StringUtils.hasText(productCode)) {
            return false;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        if (!lower.contains("search.json") || lower.contains("search.model.json") || lower.contains("/rest/v2/")) {
            return false;
        }
        String query = queryParam(url, "query");
        if (!StringUtils.hasText(query)) {
            return false;
        }
        String decoded = decode(query).trim().toLowerCase(Locale.ROOT);
        String code = productCode.trim().toLowerCase(Locale.ROOT);
        return decoded.equals(code) || decoded.startsWith(code + ":");
    }

    public static JsonNode pickBest(List<JsonNode> bodies, String productCode) {
        if (bodies == null || bodies.isEmpty() || !StringUtils.hasText(productCode)) {
            return null;
        }
        JsonNode withProduct = null;
        for (JsonNode body : bodies) {
            if (!BcrsPlpProductParser.productPresent(body, productCode)) {
                continue;
            }
            if (BcrsPlpProductParser.eligibleFlagForProduct(body, productCode)) {
                return body;
            }
            if (withProduct == null) {
                withProduct = body;
            }
        }
        return withProduct;
    }

    private static String queryParam(String url, String name) {
        try {
            String rawQuery = URI.create(url).getRawQuery();
            if (!StringUtils.hasText(rawQuery)) {
                return "";
            }
            for (String pair : rawQuery.split("&")) {
                int eq = pair.indexOf('=');
                String key = eq >= 0 ? pair.substring(0, eq) : pair;
                if (name.equalsIgnoreCase(decode(key))) {
                    return eq >= 0 ? pair.substring(eq + 1) : "";
                }
            }
            return "";
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String decode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return value;
        }
    }
}
