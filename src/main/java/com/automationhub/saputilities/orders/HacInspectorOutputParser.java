package com.automationhub.saputilities.orders;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class HacInspectorOutputParser {

    private static final Pattern BLOCK = Pattern.compile(
            "###BEGIN_INSPECTOR###\\s*(.*?)\\s*###END_INSPECTOR###",
            Pattern.DOTALL);
    private final ObjectMapper objectMapper = new ObjectMapper();

    public Map<String, Object> parse(String output) {
        if (!StringUtils.hasText(output)) {
            return Map.of();
        }
        Matcher matcher = BLOCK.matcher(output);
        if (!matcher.find()) {
            return Map.of();
        }
        String json = matcher.group(1).trim();
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() { });
        } catch (Exception ex) {
            throw new IllegalArgumentException("Inspector JSON could not be parsed: " + ex.getMessage());
        }
    }

    public String errorOf(Map<String, Object> snapshot, String output) {
        if (snapshot != null && snapshot.get("error") != null) {
            return String.valueOf(snapshot.get("error"));
        }
        if (snapshot != null && hasIdentity(snapshot)) {
            return null;
        }
        if (StringUtils.hasText(output) && output.contains("Script execution has failed")) {
            int start = output.indexOf("reason:");
            if (start >= 0) {
                int end = output.indexOf('\n', start);
                String reason = end > start ? output.substring(start, end) : output.substring(start);
                return reason.replace("reason:", "").trim();
            }
            return "HAC Groovy failed. See HAC log.";
        }
        return "Inspector dump was empty. See HAC log.";
    }

    private static boolean hasIdentity(Map<String, Object> snapshot) {
        if (hasText(snapshot.get("code")) || hasText(snapshot.get("uid"))
                || hasText(snapshot.get("ciamUID")) || hasText(snapshot.get("cardNumber"))) {
            return true;
        }
        Object atlas = snapshot.get("atlas");
        if (atlas instanceof Map<?, ?> map) {
            return map.get("bean") != null;
        }
        return false;
    }

    private static boolean hasText(Object value) {
        return value != null && StringUtils.hasText(String.valueOf(value));
    }
}
