package com.automationhub.commerce;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Parses OCC GET {@code /carts/{cartId}/getAllTotalUnitCount}, which returns
 * {@code { "carts": [ { "cartId", "type", "count", "cart": { "totalUnitCount" } } ] }}.
 */
public final class OccCartUnitCount {

    public static final String TRAVELLER = "TRAVELLER";
    public static final String NONTRAVELLER = "NONTRAVELLER";
    public static final String SHOP_TOGETHER_SUFFIX = "_SHOPTOGETHER";

    private OccCartUnitCount() {
    }

    public record Bag(String type, String cartId, int count) {
        public boolean shopTogether() {
            return type != null && type.contains(SHOP_TOGETHER_SUFFIX);
        }

        public String travelMode() {
            if (!StringUtils.hasText(type)) {
                return "";
            }
            return type.replace(SHOP_TOGETHER_SUFFIX, "");
        }
    }

    public static int of(JsonNode body, String cartId) {
        Bag match = bagForCartId(body, cartId);
        if (match != null) {
            return match.count();
        }
        return bags(body).stream().mapToInt(Bag::count).sum();
    }

    public static List<Bag> bags(JsonNode body) {
        List<Bag> out = new ArrayList<>();
        if (body == null || body.isNull() || body.isMissingNode()) {
            return out;
        }
        JsonNode carts = body.path("carts");
        if (carts.isArray() && carts.size() > 0) {
            for (JsonNode row : carts) {
                String type = row.path("type").asText(row.path("typeName").asText(""));
                String id = row.path("cartId").asText("");
                out.add(new Bag(type, id, rowCount(row)));
            }
            return out;
        }
        out.add(new Bag(body.path("type").asText(""), body.path("cartId").asText(""), rowCount(body)));
        return out;
    }

    public static Bag bagForCartId(JsonNode body, String cartId) {
        if (!StringUtils.hasText(cartId)) {
            return null;
        }
        for (Bag bag : bags(body)) {
            if (cartId.equals(bag.cartId())) {
                return bag;
            }
        }
        return null;
    }

    public static Bag firstShopTogether(JsonNode body) {
        Bag empty = null;
        for (Bag bag : bags(body)) {
            if (!bag.shopTogether() || !StringUtils.hasText(bag.cartId())) {
                continue;
            }
            if (bag.count() > 0) {
                return bag;
            }
            if (empty == null) {
                empty = bag;
            }
        }
        return empty;
    }

    public static Bag bagForMode(JsonNode body, String travelMode, boolean shopTogether) {
        if (!StringUtils.hasText(travelMode)) {
            return null;
        }
        for (Bag bag : bags(body)) {
            if (travelMode.equalsIgnoreCase(bag.travelMode()) && bag.shopTogether() == shopTogether) {
                return bag;
            }
        }
        return null;
    }

    private static int rowCount(JsonNode row) {
        if (row == null || row.isNull() || row.isMissingNode()) {
            return 0;
        }
        if (row.hasNonNull("count")) {
            return Math.max(0, row.path("count").asInt(0));
        }
        JsonNode nested = row.path("cart").path("totalUnitCount");
        if (!nested.isMissingNode() && !nested.isNull()) {
            return Math.max(0, nested.asInt(0));
        }
        if (row.hasNonNull("totalUnitCount")) {
            return Math.max(0, row.path("totalUnitCount").asInt(0));
        }
        return 0;
    }
}
