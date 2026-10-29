package com.automationhub.commerce;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Mixed carts return one {@code shippingOptions} row per shipping mode from
 * {@code GET .../getDeliveryOptions}. {@code POST .../saveDeliveryDetails} must send every row.
 * Landside stays on {@code POST .../saveLandsideDeliveryInfo}.
 */
public final class OccDeliveryPayloads {

    private OccDeliveryPayloads() {
    }

    public static List<Map<String, Object>> unionShippingOptions(
            List<Map<String, Object>> selected,
            List<Map<String, Object>> live) {
        LinkedHashMap<String, Map<String, Object>> byCode = new LinkedHashMap<>();
        addRows(byCode, live);
        addRows(byCode, selected);
        return new ArrayList<>(byCode.values());
    }

    private static void addRows(LinkedHashMap<String, Map<String, Object>> byCode, List<Map<String, Object>> rows) {
        if (rows == null) {
            return;
        }
        for (Map<String, Object> row : rows) {
            if (row == null) {
                continue;
            }
            String code = codeOf(row);
            if (code.isEmpty()) {
                continue;
            }
            byCode.put(code, row);
        }
    }

    private static String codeOf(Map<String, Object> row) {
        Object code = row.get("code");
        return code == null ? "" : String.valueOf(code).trim();
    }
}
