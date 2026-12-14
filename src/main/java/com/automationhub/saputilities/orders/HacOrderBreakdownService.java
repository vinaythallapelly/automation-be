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
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class HacOrderBreakdownService {

    private static final Pattern BLOCK = Pattern.compile(
            "###BEGIN_BREAKDOWN###\\s*(.*?)\\s*###END_BREAKDOWN###",
            Pattern.DOTALL);

    private final HacGroovyRunner hacGroovyRunner;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public HacInspectorResponse run(HacFileRequest request) {
        HacFileRequest safe = request == null ? new HacFileRequest() : request;
        if (!StringUtils.hasText(safe.getOrderCode())) {
            throw new IllegalArgumentException("ORDER_CODE is required.");
        }
        String env = StringUtils.hasText(safe.getEnv()) ? safe.getEnv().trim().toLowerCase(Locale.ROOT) : "local";
        String script = loadScript(safe.getOrderCode().trim());
        String hacUrl = hacGroovyRunner.resolveHacUrl(env, safe.getHacUrl());
        try {
            String output = hacGroovyRunner.execute(HacGroovyRunner.Run.builder()
                    .env(env)
                    .hacUrl(safe.getHacUrl())
                    .username(safe.getHacUsername())
                    .password(safe.getHacPassword())
                    .script(script)
                    .commit(false)
                    .headless(safe.isHeadless())
                    .timeoutSeconds(120)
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
            log.error("Order breakdown failed: {}", ex.getMessage(), ex);
            return HacInspectorResponse.builder()
                    .ok(false)
                    .env(env)
                    .hacUrl(hacUrl)
                    .script(script)
                    .error(ex.getMessage())
                    .build();
        }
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
            throw new IllegalArgumentException("Breakdown JSON could not be parsed: " + ex.getMessage());
        }
    }

    String errorOf(Map<String, Object> snapshot, String output) {
        if (snapshot != null && snapshot.get("error") != null) {
            return String.valueOf(snapshot.get("error"));
        }
        if (snapshot != null && snapshot.get("code") != null && StringUtils.hasText(String.valueOf(snapshot.get("code")))) {
            return null;
        }
        if (StringUtils.hasText(output)) {
            if (output.contains("Script execution has failed")
                    || output.contains("Compilation failed")
                    || output.contains("MultipleCompilationErrorsException")) {
                int start = output.indexOf("reason:");
                if (start >= 0) {
                    int end = output.indexOf('\n', start);
                    String reason = end > start ? output.substring(start, end) : output.substring(start);
                    return reason.replace("reason:", "").trim();
                }
                return firstUsefulLine(output);
            }
            String useful = firstUsefulLine(output);
            if (useful != null) {
                return "Breakdown dump was empty. " + useful;
            }
        }
        return "Breakdown dump was empty. See HAC log.";
    }

    private String firstUsefulLine(String output) {
        for (String line : output.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()
                    || trimmed.startsWith("<")
                    || trimmed.startsWith("{")
                    || trimmed.toLowerCase(Locale.ROOT).contains("console")) {
                continue;
            }
            if (trimmed.contains("Exception")
                    || trimmed.contains("failed")
                    || trimmed.contains("error")
                    || trimmed.contains("groovy")) {
                return trimmed.length() > 300 ? trimmed.substring(0, 300) : trimmed;
            }
        }
        return null;
    }

    private String loadScript(String orderCode) {
        try (var in = new ClassPathResource("hac/order-breakdown.groovy").getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("__ORDER_CODE__", orderCode.replace("\\", "\\\\").replace("\"", "\\\""));
        } catch (Exception ex) {
            throw new RuntimeException("Could not load order-breakdown.groovy", ex);
        }
    }
}
