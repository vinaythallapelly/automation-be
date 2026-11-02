package com.automationhub.service;

import org.springframework.util.StringUtils;

final class TrexCurl {

    private TrexCurl() {
    }

    static String post(String url, String apiKey, String jsonBody) {
        StringBuilder curl = new StringBuilder();
        curl.append("curl --request POST \\\n");
        curl.append("  --url ").append(quote(url)).append(" \\\n");
        curl.append("  --header ").append(quote("Content-Type: application/json")).append(" \\\n");
        curl.append("  --header ").append(quote("Accept: application/json")).append(" \\\n");
        curl.append("  --header ").append(quote("x-api-key: " + (apiKey == null ? "" : apiKey))).append(" \\\n");
        curl.append("  --data ").append(quote(jsonBody == null ? "" : jsonBody));
        return curl.toString();
    }

    static String quote(String value) {
        String text = value == null ? "" : value;
        if (!StringUtils.hasText(text)) {
            return "''";
        }
        return "'" + text.replace("'", "'\\''") + "'";
    }
}
