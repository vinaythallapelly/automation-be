package com.automationhub.commerce;

import com.automationhub.config.CommerceProperties;
import org.springframework.util.StringUtils;

import java.util.Locale;

/**
 * OCC lives on api-sap-* / local Hybris :9002. HAC/Backoffice live on sb-commerce-*.
 * Using the HAC host for product search returns Tomcat 404 HTML.
 */
public final class OccHost {

    private OccHost() {
    }

    public static String defaultHost(String env) {
        String id = env == null ? "" : env.trim().toLowerCase(Locale.ROOT);
        return switch (id) {
            case "local", "localhost" -> "https://localhost:9002";
            case "uat", "uat2" -> "https://api-sap-uat.ishopchangi.com";
            case "sit", "dev" -> "https://api-sap-dev.ishopchangi.com";
            default -> null;
        };
    }

    public static boolean isOcc(String url) {
        if (!StringUtils.hasText(url)) {
            return false;
        }
        String value = url.trim().toLowerCase(Locale.ROOT);
        if (value.contains("/hac") || value.contains("/backoffice") || value.contains("sb-commerce")
                || value.contains("uat2.ishopchangi") || value.contains("uat3.ishopchangi")
                || value.contains("://dev.ishopchangi.com")) {
            return false;
        }
        return value.contains("api-sap")
                || value.contains("localhost")
                || value.contains("127.0.0.1")
                || value.contains(":9002")
                || value.contains("cagcommercewebservices");
    }

    public static String heal(String env, String hostBase) {
        if (isOcc(hostBase)) {
            return trimSlash(hostBase);
        }
        String fallback = defaultHost(env);
        return fallback != null ? fallback : trimSlash(hostBase);
    }

    public static void apply(String env, CommerceProperties.Target target) {
        if (target == null) {
            return;
        }
        String previous = trimSlash(target.getHostBase());
        String next = heal(env, previous);
        if (!StringUtils.hasText(next) || next.equals(previous)) {
            return;
        }
        target.setTokenUrl(rewrite(target.getTokenUrl(), previous, next));
        target.setWechatTokenUrl(rewrite(target.getWechatTokenUrl(), previous, next));
        target.setHostBase(next);
    }

    private static String rewrite(String value, String from, String to) {
        if (!StringUtils.hasText(value) || !StringUtils.hasText(from) || !StringUtils.hasText(to)) {
            return value;
        }
        if (value.startsWith(from)) {
            return to + value.substring(from.length());
        }
        if (!isOcc(value)) {
            return to + "/defaultauthorizationserver/oauth/token";
        }
        return value;
    }

    private static String trimSlash(String value) {
        if (!StringUtils.hasText(value)) {
            return "";
        }
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value.trim();
    }
}
