package com.automationhub.saputilities.orders;

import com.automationhub.saputilities.hac.HacGroovyRunner;

import com.automationhub.saputilities.files.HacFileRequest;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class HacOrderExportService {

    static final int MAX_ORDERS = 15;
    private static final Pattern BLOCK = Pattern.compile(
            "###BEGIN_EXPORT###\\s*(.*?)\\s*###END_EXPORT###",
            Pattern.DOTALL);
    private static final Pattern CODE = Pattern.compile("^[A-Za-z0-9._-]{1,40}$");

    private final HacGroovyRunner hacGroovyRunner;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public HacInspectorResponse run(HacFileRequest request) {
        HacFileRequest safe = request == null ? new HacFileRequest() : request;
        List<String> codes = parseOrderCodes(safe.getOrderCode());
        String env = StringUtils.hasText(safe.getEnv()) ? safe.getEnv().trim().toLowerCase(Locale.ROOT) : "local";
        String script = loadScript(codes);
        String hacUrl = hacGroovyRunner.resolveHacUrl(env, safe.getHacUrl());
        int timeout = Math.min(90 + (codes.size() * 25), 420);
        try {
            String output = hacGroovyRunner.execute(HacGroovyRunner.Run.builder()
                    .env(env)
                    .hacUrl(safe.getHacUrl())
                    .username(safe.getHacUsername())
                    .password(safe.getHacPassword())
                    .script(script)
                    .commit(false)
                    .headless(safe.isHeadless())
                    .timeoutSeconds(timeout)
                    .build());
            Map<String, Object> snapshot = parse(output);
            String error = errorOf(snapshot, output);
            return HacInspectorResponse.builder()
                    .ok(error == null)
                    .env(env)
                    .hacUrl(hacUrl)
                    .script(script)
                    .output(output)
                    .snapshot(error == null ? snapshot : Map.of())
                    .error(error)
                    .build();
        } catch (Exception ex) {
            log.error("Order export failed: {}", ex.getMessage(), ex);
            return HacInspectorResponse.builder()
                    .ok(false)
                    .env(env)
                    .hacUrl(hacUrl)
                    .script(script)
                    .error(ex.getMessage())
                    .build();
        }
    }

    List<String> parseOrderCodes(String raw) {
        LinkedHashSet<String> codes = new LinkedHashSet<>();
        if (!StringUtils.hasText(raw)) {
            throw new IllegalArgumentException("Paste at least one order code.");
        }
        for (String part : raw.split("[,;\\s]+")) {
            String code = part.trim();
            if (code.isEmpty()) {
                continue;
            }
            if (!CODE.matcher(code).matches()) {
                throw new IllegalArgumentException("Invalid order code: " + code);
            }
            codes.add(code);
        }
        if (codes.isEmpty()) {
            throw new IllegalArgumentException("Paste at least one order code.");
        }
        if (codes.size() > MAX_ORDERS) {
            throw new IllegalArgumentException("Maximum " + MAX_ORDERS + " order codes.");
        }
        return new ArrayList<>(codes);
    }

    Map<String, Object> parse(String output) {
        if (!StringUtils.hasText(output)) {
            return Map.of();
        }
        Matcher matcher = BLOCK.matcher(output);
        if (!matcher.find()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(matcher.group(1).trim(), new TypeReference<Map<String, Object>>() { });
        } catch (Exception ex) {
            throw new IllegalArgumentException("Export JSON could not be parsed: " + ex.getMessage());
        }
    }

    String errorOf(Map<String, Object> snapshot, String output) {
        if (snapshot != null && snapshot.get("error") != null) {
            return String.valueOf(snapshot.get("error"));
        }
        if (snapshot != null && snapshot.get("orders") instanceof List<?> orders && !orders.isEmpty()) {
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
        return "Export dump was empty. See HAC log.";
    }

    private String loadScript(List<String> codes) {
        try (var in = new ClassPathResource("hac/order-export.groovy").getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("__ORDER_CODES__", String.join(",", codes));
        } catch (Exception ex) {
            throw new RuntimeException("Could not load order-export.groovy", ex);
        }
    }
}
