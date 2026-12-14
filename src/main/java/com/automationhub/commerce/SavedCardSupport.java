package com.automationhub.commerce;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Maps OCC saved-card payloads onto the fields checkout needs to pay again.
 * Hybris stores a card on the customer only after 2C2P returns storeCardUniqueID,
 * which happens when preparePaymentRequest is sent with storeCard=Y.
 */
public final class SavedCardSupport {

    private SavedCardSupport() {
    }

    public static String storeCardFlag(String storeCard) {
        return storeCard != null && "Y".equalsIgnoreCase(storeCard.trim()) ? "Y" : "N";
    }

    static List<Map<String, Object>> fromPaymentPage(JsonNode page) {
        if (page == null || page.isNull() || page.isMissingNode()) {
            return List.of();
        }
        return fromArray(page.path("savedCards"));
    }

    static List<Map<String, Object>> fromPaymentDetails(JsonNode details) {
        if (details == null || details.isNull() || details.isMissingNode()) {
            return List.of();
        }
        if (details.path("paymentInfos").isArray()) {
            return fromArray(details.path("paymentInfos"));
        }
        return fromArray(details.path("payments"));
    }

    public static String reusableToken(List<Map<String, Object>> savedCards, String cardNumber) {
        String lastFour = lastFour(cardNumber);
        if (lastFour.isEmpty() || savedCards == null) {
            return "";
        }
        String fallback = "";
        for (Map<String, Object> card : savedCards) {
            if (card == null) {
                continue;
            }
            String token = text(card.get("storeCardUniqueID"));
            if (token.isEmpty() || !lastFour.equals(lastFour(text(card.get("cardNumber"))))) {
                continue;
            }
            if (Boolean.TRUE.equals(card.get("defaultPayment"))) {
                return token;
            }
            if (fallback.isEmpty()) {
                fallback = token;
            }
        }
        return fallback;
    }

    static String lastFour(String cardNumber) {
        if (cardNumber == null) {
            return "";
        }
        String digits = cardNumber.replaceAll("\\D", "");
        if (digits.length() < 4) {
            return "";
        }
        return digits.substring(digits.length() - 4);
    }

    private static List<Map<String, Object>> fromArray(JsonNode cards) {
        List<Map<String, Object>> savedCards = new ArrayList<>();
        if (cards == null || !cards.isArray()) {
            return savedCards;
        }
        for (JsonNode card : cards) {
            Map<String, Object> mapped = mapCard(card);
            if (mapped != null) {
                savedCards.add(mapped);
            }
        }
        return savedCards;
    }

    private static Map<String, Object> mapCard(JsonNode card) {
        if (card == null || !card.isObject()) {
            return null;
        }
        String token = card.path("storeCardUniqueID").asText("");
        if (token.isBlank()) {
            return null;
        }
        if (card.has("saved") && !card.path("saved").asBoolean(true)) {
            return null;
        }
        Map<String, Object> mapped = new LinkedHashMap<>();
        mapped.put("id", card.path("id").asText(""));
        mapped.put("cardNumber", card.path("cardNumber").asText(""));
        mapped.put("cardType", cardType(card.path("cardType")));
        mapped.put("expiryMonth", card.path("expiryMonth").asText(""));
        mapped.put("expiryYear", card.path("expiryYear").asText(""));
        mapped.put("accountHolderName", card.path("accountHolderName").asText(""));
        mapped.put("defaultPayment", card.path("defaultPayment").asBoolean(false)
                || card.path("defaultPaymentInfo").asBoolean(false));
        mapped.put("storeCardUniqueID", token);
        mapped.put("bankName", card.path("bankName").asText(""));
        mapped.put("saved", true);
        return mapped;
    }

    private static String cardType(JsonNode cardType) {
        if (cardType == null || cardType.isMissingNode() || cardType.isNull()) {
            return "";
        }
        if (cardType.isTextual()) {
            return cardType.asText("");
        }
        String code = cardType.path("code").asText("");
        return code.isBlank() ? cardType.path("name").asText("") : code;
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
