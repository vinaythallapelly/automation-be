package com.automationhub.atlas;

import com.automationhub.config.AtlasProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class AtlasRewardsClient {

    private final RestClient occRestClient;
    private final AtlasProperties properties;
    private final ObjectMapper objectMapper;

    public Call post(String name, Map<String, Object> body) {
        String url = trimSlash(properties.getBaseUrl()) + properties.getPath();
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("method", "POST");
        request.put("url", url);
        request.put("headers", Map.of(
                "x-api-key", mask(properties.getApiKey()),
                "Content-Type", "application/json"
        ));
        request.put("body", body);
        long started = System.currentTimeMillis();
        if (!StringUtils.hasText(properties.getApiKey())) {
            return new Call(name, request, null, false, "Atlas x-api-key is missing", 0);
        }
        try {
            ResponseEntity<String> response = occRestClient.post()
                    .uri(url)
                    .header("x-api-key", properties.getApiKey())
                    .header("Content-Type", "application/json")
                    .body(objectMapper.writeValueAsString(body))
                    .retrieve()
                    .toEntity(String.class);
            JsonNode json = parse(response.getBody());
            boolean ok = response.getStatusCode().is2xxSuccessful();
            return new Call(name, request, json, ok, ok ? null : "HTTP " + response.getStatusCode().value(),
                    System.currentTimeMillis() - started);
        } catch (RestClientResponseException exception) {
            return new Call(name, request, parse(exception.getResponseBodyAsString()), false,
                    "HTTP " + exception.getStatusCode().value(), System.currentTimeMillis() - started);
        } catch (Exception exception) {
            return new Call(name, request, null, false, exception.getMessage(), System.currentTimeMillis() - started);
        }
    }

    private JsonNode parse(String raw) {
        if (!StringUtils.hasText(raw)) {
            return objectMapper.missingNode();
        }
        try {
            return objectMapper.readTree(raw);
        } catch (Exception exception) {
            return objectMapper.getNodeFactory().textNode(raw);
        }
    }

    private static String trimSlash(String url) {
        if (!StringUtils.hasText(url)) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String mask(String key) {
        if (!StringUtils.hasText(key) || key.length() < 8) {
            return "••••";
        }
        return key.substring(0, 4) + "…" + key.substring(key.length() - 4);
    }

    public record Call(String name, Map<String, Object> request, JsonNode response, boolean httpOk, String error, long durationMs) {
    }
}
