package com.automationhub.commerce;

import org.springframework.util.StringUtils;

public final class OccChannel {

    private OccChannel() {
    }

    public static String normalize(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "isc";
        }
        String value = raw.trim().toLowerCase();
        if ("wechat".equals(value) || "wcmp".equals(value)
                || "wechat_mini".equals(value) || "wechat-mini".equals(value)) {
            return "wechat";
        }
        return "isc";
    }

    public static boolean wechatClientId(String clientId) {
        if (!StringUtils.hasText(clientId)) {
            return false;
        }
        String lower = clientId.trim().toLowerCase();
        return lower.contains("wechat") || lower.contains("wcmp") || lower.contains("mobileapp");
    }

    public static String fromClientId(String clientId) {
        return wechatClientId(clientId) ? "wechat" : "isc";
    }
}
