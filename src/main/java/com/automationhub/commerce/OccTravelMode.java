package com.automationhub.commerce;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.util.StringUtils;

public final class OccTravelMode {

    private OccTravelMode() {
    }

    public static String ofCheckout(String checkoutType) {
        if (!StringUtils.hasText(checkoutType)) {
            return "";
        }
        String type = checkoutType.trim();
        if ("HOMEDELIVERYNONTRAVELLER".equalsIgnoreCase(type)
                || "LANDSIDE".equalsIgnoreCase(type)
                || "CHANGICONNECT".equalsIgnoreCase(type)) {
            return OccCartUnitCount.NONTRAVELLER;
        }
        return OccCartUnitCount.TRAVELLER;
    }

    public static String ofCart(JsonNode cart) {
        if (cart == null) {
            return "";
        }
        JsonNode groups = cart.path("cartGroups");
        if (groups.isArray()) {
            for (JsonNode group : groups) {
                String mode = ofCheckout(group.path("checkoutType").asText(""));
                if (StringUtils.hasText(mode)) {
                    return mode;
                }
                JsonNode shops = group.path("entryGroups");
                if (shops.isArray()) {
                    for (JsonNode shop : shops) {
                        JsonNode entries = shop.path("orderEntries");
                        if (entries.isArray()) {
                            for (JsonNode entry : entries) {
                                String nested = ofCheckout(entry.path("checkoutType").asText(""));
                                if (StringUtils.hasText(nested)) {
                                    return nested;
                                }
                            }
                        }
                    }
                }
            }
        }
        JsonNode entries = cart.path("entries");
        if (entries.isArray()) {
            for (JsonNode entry : entries) {
                String mode = ofCheckout(entry.path("checkoutType").asText(""));
                if (StringUtils.hasText(mode)) {
                    return mode;
                }
            }
        }
        return "";
    }
}
