package com.automationhub.service;

import com.automationhub.dto.trex.TrexParameter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TrexQueryBinder {

    private static final Pattern SLOT = Pattern.compile("%s");
    private static final Pattern KEY_TAIL = Pattern.compile("([A-Za-z][A-Za-z0-9_]*)[^A-Za-z0-9_]*$");

    private TrexQueryBinder() {
    }

    static List<TrexParameter> describe(String query) {
        List<TrexParameter> parameters = new ArrayList<>();
        if (!StringUtils.hasText(query)) {
            return parameters;
        }
        String template = query.trim();
        Map<String, Integer> used = new LinkedHashMap<>();
        for (int index : slotIndexes(template)) {
            boolean jsonBody = jsonBodySlot(template, index);
            String name = keyBefore(template, index);
            if (!StringUtils.hasText(name) || "query".equals(name)) {
                name = jsonBody ? "body" : "value";
            }
            int count = used.merge(name, 1, Integer::sum);
            if (count > 1) {
                name = name + "_" + count;
            }
            parameters.add(TrexParameter.builder().name(name).jsonBody(jsonBody).build());
        }
        return parameters;
    }

    static String bind(ObjectMapper mapper, String query, String body) {
        if (!StringUtils.hasText(query)) {
            throw new IllegalArgumentException("query is required.");
        }
        String template = query.trim();
        List<Integer> slots = slotIndexes(template);
        if (slots.isEmpty()) {
            return wrapIfNeeded(mapper, template);
        }
        JsonNode payload = parseBody(mapper, body, slots.size());
        String filled = template;
        int offset = 0;
        for (int i = 0; i < slots.size(); i++) {
            int at = filled.indexOf("%s", offset);
            if (at < 0) {
                throw new IllegalArgumentException("TREX query is missing %s placeholder " + (i + 1));
            }
            String replacement = argument(mapper, template, slots.get(i), payload, i);
            filled = filled.substring(0, at) + replacement + filled.substring(at + 2);
            offset = at + replacement.length();
        }
        return wrapIfNeeded(mapper, filled);
    }

    private static List<Integer> slotIndexes(String template) {
        List<Integer> indexes = new ArrayList<>();
        Matcher matcher = SLOT.matcher(template);
        while (matcher.find()) {
            indexes.add(matcher.start());
        }
        return indexes;
    }

    private static JsonNode parseBody(ObjectMapper mapper, String body, int slots) {
        if (!StringUtils.hasText(body)) {
            throw new IllegalArgumentException("body JSON is required when the query contains %s.");
        }
        try {
            return mapper.readTree(body.trim());
        } catch (Exception exception) {
            if (slots == 1) {
                return mapper.getNodeFactory().textNode(body.trim());
            }
            throw new IllegalArgumentException("body must be JSON: " + exception.getMessage());
        }
    }

    private static String argument(ObjectMapper mapper, String template, int slotIndex, JsonNode payload, int slot) {
        boolean jsonBody = jsonBodySlot(template, slotIndex);
        JsonNode value = valueForSlot(template, slotIndex, payload, slot, jsonBody);
        if (jsonBody) {
            return appsyncBodyData(mapper, mapper.convertValue(value, Object.class));
        }
        if (value == null || value.isNull()) {
            return "";
        }
        if (value.isTextual()) {
            return value.asText();
        }
        if (value.isNumber() || value.isBoolean()) {
            return value.asText();
        }
        try {
            String json = mapper.writeValueAsString(value);
            return json.startsWith("\"") && json.endsWith("\"") ? json.substring(1, json.length() - 1) : json;
        } catch (Exception exception) {
            return String.valueOf(value);
        }
    }

    private static JsonNode valueForSlot(String template, int slotIndex, JsonNode payload, int slot, boolean jsonBody) {
        if (payload.isArray()) {
            if (slot >= payload.size()) {
                throw new IllegalArgumentException("body array needs " + (slot + 1) + " value(s) for this query.");
            }
            return payload.get(slot);
        }
        if (payload.isTextual() || payload.isNumber() || payload.isBoolean()) {
            return payload;
        }
        String key = keyBefore(template, slotIndex);
        if (StringUtils.hasText(key) && payload.has(key) && !jsonBody) {
            return payload.get(key);
        }
        if (jsonBody) {
            return payload;
        }
        if (StringUtils.hasText(key) && payload.has(key)) {
            return payload.get(key);
        }
        throw new IllegalArgumentException("body is missing field '" + key + "' for %s placeholder " + (slot + 1));
    }

    static boolean jsonBodySlot(String template, int slotIndex) {
        String before = template.substring(0, slotIndex);
        int start = Math.max(0, before.length() - 32);
        String tail = before.substring(start);
        if (tail.endsWith("ecsChabMigration(")) {
            return true;
        }
        return tail.matches("(?s).*(?<![\\\\\"])\\b(body|pathParameters):\\s*$");
    }

    static String keyBefore(String template, int slotIndex) {
        String before = template.substring(0, slotIndex);
        Matcher matcher = KEY_TAIL.matcher(before);
        return matcher.find() ? matcher.group(1) : "";
    }

    static String appsyncBodyData(ObjectMapper mapper, Object object) {
        try {
            String objectData = mapper.writeValueAsString(mapper.writeValueAsString(mapper.writeValueAsString(object)));
            if (object instanceof String) {
                return objectData.substring(3, objectData.length() - 3);
            }
            return objectData.substring(1, objectData.length() - 1);
        } catch (Exception exception) {
            throw new IllegalArgumentException("Could not encode TREX body: " + exception.getMessage());
        }
    }

    private static String wrapIfNeeded(ObjectMapper mapper, String template) {
        if (template.startsWith("{")) {
            return template;
        }
        try {
            return mapper.writeValueAsString(java.util.Map.of("query", template));
        } catch (Exception exception) {
            throw new IllegalArgumentException("Could not wrap GraphQL query: " + exception.getMessage());
        }
    }
}
