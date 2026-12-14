package com.automationhub.saputilities.orders;

import com.automationhub.saputilities.hac.HacGroovyRunner;

import com.automationhub.saputilities.files.HacFileRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class HacOrderInspectorService {

    private final HacGroovyRunner hacGroovyRunner;
    private final HacInspectorOutputParser parser;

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
            Map<String, Object> snapshot = parser.parse(output);
            String error = parser.errorOf(snapshot, output);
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
            log.error("Order inspector failed: {}", ex.getMessage(), ex);
            return HacInspectorResponse.builder()
                    .ok(false)
                    .env(env)
                    .hacUrl(hacUrl)
                    .script(script)
                    .error(ex.getMessage())
                    .build();
        }
    }

    private String loadScript(String orderCode) {
        try (var in = new ClassPathResource("hac/order-inspector.groovy").getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("__ORDER_CODE__", orderCode.replace("\\", "\\\\").replace("\"", "\\\""));
        } catch (Exception ex) {
            throw new RuntimeException("Could not load order-inspector.groovy", ex);
        }
    }
}
