package com.automationhub.service;

import com.automationhub.dto.HacDocumentRequest;
import com.automationhub.dto.HacEmailTypeResponse;
import com.automationhub.dto.HacFileResponse;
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
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class HacDocumentService {

    private static final Set<String> KNOWN = Set.of(
            "RECEIPT_A", "RECEIPT_B", "DO_SLIP", "ACK_SLIP",
            "DROPSHIP_ACK", "AIRWAY_BILL", "CANCELLED", "ALL"
    );

    private final HacGroovyRunner hacGroovyRunner;
    private final HacFileOutputParser parser;

    public List<HacEmailTypeResponse> types() {
        return List.of(
                type("RECEIPT_A", "Receipt A", "ORDER_CODE"),
                type("RECEIPT_B", "Receipt B", "ORDER_CODE"),
                type("DO_SLIP", "DO slip (delivery order)", "ORDER_CODE"),
                type("ACK_SLIP", "ACK slip", "ORDER_CODE"),
                type("DROPSHIP_ACK", "Dropship ACK", "ORDER_CODE"),
                type("AIRWAY_BILL", "Airway bill", "ORDER_CODE"),
                type("CANCELLED", "Cancelled order / cancel slip", "ORDER_CODE")
        );
    }

    public HacFileResponse preview(HacDocumentRequest request) {
        HacDocumentRequest safe = request == null ? new HacDocumentRequest() : request;
        List<String> documents = normalize(safe.getDocuments());
        validate(safe);
        String script = render(safe, documents);
        return HacFileResponse.builder()
                .ok(true)
                .env(env(safe))
                .hacUrl(hacGroovyRunner.resolveHacUrl(env(safe), safe.getHacUrl()))
                .script(script)
                .files(List.of())
                .build();
    }

    public HacFileResponse run(HacDocumentRequest request) {
        HacDocumentRequest safe = request == null ? new HacDocumentRequest() : request;
        List<String> documents = normalize(safe.getDocuments());
        validate(safe);
        String script = render(safe, documents);
        String hacUrl = hacGroovyRunner.resolveHacUrl(env(safe), safe.getHacUrl());
        log.info("HAC documents run env={} envFolder={} order={} docs={}",
                env(safe), envFolder(safe), safe.getOrderCode(), documents);
        try {
            String output = hacGroovyRunner.execute(HacGroovyRunner.Run.builder()
                    .env(env(safe))
                    .hacUrl(safe.getHacUrl())
                    .username(safe.getHacUsername())
                    .password(safe.getHacPassword())
                    .script(script)
                    .commit(false)
                    .headless(safe.isHeadless())
                    .timeoutSeconds(180)
                    .build());
            return HacFileResponse.builder()
                    .ok(true)
                    .env(env(safe))
                    .hacUrl(hacUrl)
                    .script(script)
                    .output(output)
                    .files(parser.parse(output))
                    .build();
        } catch (Exception ex) {
            log.error("HAC documents run failed: {}", ex.getMessage(), ex);
            return HacFileResponse.builder()
                    .ok(false)
                    .env(env(safe))
                    .hacUrl(hacUrl)
                    .script(script)
                    .error(ex.getMessage())
                    .files(List.of())
                    .build();
        }
    }

    private void validate(HacDocumentRequest request) {
        if (!StringUtils.hasText(request.getOrderCode())) {
            throw new IllegalArgumentException("ORDER_CODE is required. Use the Hybris order code (for example C2609222004).");
        }
    }

    private String render(HacDocumentRequest request, List<String> documents) {
        return load()
                .replace("__ORDER_CODE__", groovyString(request.getOrderCode()))
                .replace("__DOCUMENTS__", groovyList(documents))
                .replace("__ENV_FOLDER__", groovyString(envFolder(request)))
                .replace("__PRESIGN__", String.valueOf(request.isPresign()));
    }

    String envFolder(HacDocumentRequest request) {
        if (request != null && StringUtils.hasText(request.getEnvFolder())) {
            return request.getEnvFolder().trim().toLowerCase(Locale.ROOT);
        }
        return envFolderFor(env(request == null ? new HacDocumentRequest() : request));
    }

    String envFolderFor(String env) {
        String value = env == null ? "local" : env.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "uat", "uat2" -> "uat";
            case "prod", "production" -> "prod";
            case "dev" -> "dev";
            case "sit" -> "local";
            default -> "local";
        };
    }

    private List<String> normalize(List<String> documents) {
        if (documents == null || documents.isEmpty()) {
            return List.of("ALL");
        }
        LinkedHashSet<String> clean = new LinkedHashSet<>();
        for (String raw : documents) {
            if (!StringUtils.hasText(raw)) {
                continue;
            }
            String token = raw.trim().toUpperCase(Locale.ROOT).replace(' ', '_');
            if ("ALL".equals(token)) {
                return List.of("ALL");
            }
            if (!KNOWN.contains(token)) {
                throw new IllegalArgumentException("Unknown document type: " + raw);
            }
            clean.add(token);
        }
        return new ArrayList<>(clean);
    }

    private String load() {
        try (var in = new ClassPathResource("hac/order-documents.groovy").getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new RuntimeException("Could not load hac/order-documents.groovy", ex);
        }
    }

    private String env(HacDocumentRequest request) {
        if (!StringUtils.hasText(request.getEnv())) {
            return "local";
        }
        return request.getEnv().trim().toLowerCase(Locale.ROOT);
    }

    private String groovyString(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private String groovyList(List<String> values) {
        return values.stream()
                .map(value -> "\"" + groovyString(value) + "\"")
                .collect(Collectors.joining(", ", "[", "]"));
    }

    private static HacEmailTypeResponse type(String id, String label, String needs) {
        return HacEmailTypeResponse.builder()
                .id(id)
                .label(label)
                .needs(needs)
                .fields(List.of("orderCode"))
                .build();
    }
}
