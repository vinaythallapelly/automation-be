package com.automationhub.commerce;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Helpers for OCC product detail calls that fail while Hybris maps classification features.
 */
public final class OccProductFallback {

    private static final Pattern PRODUCT_CODE = Pattern.compile("(?i)mp\\d{5,}");

    private OccProductFallback() {
    }

    public static boolean isClassificationMappingFailure(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        // summarizeOccError keeps 280 characters, which can drop the trailing NullPointerError type.
        if (message.contains("ClassificationClass")
                || message.contains("ClassAttributeAssignment")
                || message.contains("getClassAttributeAssignment")) {
            return true;
        }
        return message.contains("NullPointerError") && !message.contains("\"message\"");
    }

    public static List<String> productCodesInText(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        Matcher matcher = PRODUCT_CODE.matcher(text);
        LinkedHashSet<String> codes = new LinkedHashSet<>();
        while (matcher.find()) {
            codes.add(matcher.group().toLowerCase(Locale.ROOT));
        }
        return new ArrayList<>(codes);
    }
}
