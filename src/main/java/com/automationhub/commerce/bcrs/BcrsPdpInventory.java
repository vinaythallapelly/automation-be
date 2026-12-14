package com.automationhub.commerce.bcrs;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.util.StringUtils;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class BcrsPdpInventory {

    private static final Pattern MONEY = Pattern.compile("(\\d+(?:[.,]\\d+)?)");

    private BcrsPdpInventory() {
    }

    public static boolean isInventoryUrl(String url) {
        if (!StringUtils.hasText(url)) {
            return false;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        return lower.contains("inventory.json") && !lower.contains("/rest/v2/");
    }

    public static boolean eligibleForBcrs(JsonNode root) {
        JsonNode value = findField(root, "eligibleForBcrs", "bcrsEligible");
        if (value == null || value.isNull()) {
            return false;
        }
        if (value.isBoolean()) {
            return value.asBoolean();
        }
        String text = value.asText("").toLowerCase(Locale.ROOT);
        return "true".equals(text) || "1".equals(text) || "yes".equals(text);
    }

    public static Double depositValue(JsonNode root, String locale) {
        String loc = BcrsPlpProductParser.normalizeLocale(locale);
        Double value = numberOrMoney(findField(root, loc + "BcrsDepositValue", loc + "BcrsDepositAmount"));
        if (value != null) {
            return value;
        }
        if (!"en".equals(loc)) {
            value = numberOrMoney(findField(root, "enBcrsDepositValue", "enBcrsDepositAmount"));
            if (value != null) {
                return value;
            }
        }
        return numberOrMoney(findField(root, "bcrsDepositValue", "bcrsDepositAmount"));
    }

    public static String formattedAmount(double value) {
        return String.format(Locale.US, "%.2f", value);
    }

    public static boolean depositLineMatches(String uiText, double expectedValue) {
        if (!StringUtils.hasText(uiText)) {
            return false;
        }
        String compact = uiText.replace('\u00a0', ' ').replaceAll("\\s+", " ");
        String lower = compact.toLowerCase(Locale.ROOT);
        boolean labeled = lower.contains("bcrs deposit")
                || lower.contains("bcrs 押金")
                || (lower.contains("bcrs") && compact.contains("押金"))
                || lower.contains("refundable deposit");
        if (!labeled) {
            return false;
        }
        String expected = formattedAmount(expectedValue);
        String alt = expected.replaceAll("0+$", "").replaceAll("\\.$", "");
        return compact.contains(expected) || compact.contains(expected.replace('.', ','))
                || (alt.length() > 0 && compact.contains(alt));
    }

    public static boolean uiMatchesSap(String uiText, BcrsSapOffer sap) {
        return uiMatchesSap(uiText, sap, 1);
    }

    public static boolean uiMatchesSap(String uiText, BcrsSapOffer sap, int qty) {
        if (sap == null || sap.getBcrsDepositAmount() == null || qty < 1) {
            return false;
        }
        double unit = sap.getBcrsDepositAmount();
        if (depositLineMatches(uiText, unit * qty)) {
            return true;
        }
        Integer containers = sap.getTotalBcrsContainers();
        return containers != null && containers > 1
                && depositLineMatches(uiText, unit * containers * qty);
    }

    public static boolean helpPopupMentionsBcrs(String popupText) {
        if (!StringUtils.hasText(popupText)) {
            return false;
        }
        String lower = popupText.toLowerCase(Locale.ROOT)
                .replace('\u2019', '\'')
                .replace('\u00a0', ' ');
        boolean scheme = lower.contains("beverage container return scheme")
                || popupText.contains("饮料容器");
        boolean title = lower.contains("bcrs deposit") || popupText.contains("BCRS 押金");
        boolean learnMore = lower.contains("learn more") || popupText.contains("了解更多");
        boolean refundable = lower.contains("refundable")
                || lower.contains("deposit mark")
                || popupText.contains("寄存标志");
        return scheme && (title || learnMore || refundable);
    }

    private static Double numberOrMoney(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isNumber()) {
            return value.asDouble();
        }
        return parseMoney(value.asText(""));
    }

    static Double parseMoney(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        Matcher matcher = MONEY.matcher(raw.replace(",", ""));
        if (!matcher.find()) {
            return null;
        }
        try {
            return Double.parseDouble(matcher.group(1));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    static JsonNode findField(JsonNode node, String... names) {
        if (node == null || node.isNull() || names == null) {
            return null;
        }
        if (node.isObject()) {
            for (String name : names) {
                if (node.has(name) && !node.get(name).isNull()) {
                    return node.get(name);
                }
            }
            var fields = node.fields();
            while (fields.hasNext()) {
                JsonNode found = findField(fields.next().getValue(), names);
                if (found != null) {
                    return found;
                }
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                JsonNode found = findField(child, names);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
