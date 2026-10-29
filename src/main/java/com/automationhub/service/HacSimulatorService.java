package com.automationhub.service;

import com.automationhub.dto.HacFilePayload;
import com.automationhub.dto.simulator.SimulatorBreakdownRow;
import com.automationhub.dto.simulator.SimulatorCancellationInput;
import com.automationhub.dto.simulator.SimulatorConsignmentInput;
import com.automationhub.dto.simulator.SimulatorProductInput;
import com.automationhub.dto.simulator.SimulatorRequest;
import com.automationhub.dto.simulator.SimulatorResponse;
import com.automationhub.dto.simulator.SimulatorTypeResponse;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class HacSimulatorService {

    static final Set<String> OUTPUTS = Set.of(
            "XML_SALES", "XML_REFUND", "TXT_SALES", "TXT_REFUND", "SDR", "MSR"
    );
    static final Set<String> CHECKOUT = Set.of(
            "DEPARTURE", "ARRIVAL", "LANDSIDE", "HOMEDELIVERYTRAVELLER", "HOMEDELIVERYNONTRAVELLER"
    );
    static final Set<String> SOURCES = Set.of("SAP", "MIRAKL", "CS");
    private static final Pattern BREAKDOWN = Pattern.compile(
            "###BEGIN_BREAKDOWN###\\s*(.*?)\\s*###END_BREAKDOWN###", Pattern.DOTALL);
    private static final Pattern RECON = Pattern.compile(
            "###BEGIN_RECON###\\s*(.*?)\\s*###END_RECON###", Pattern.DOTALL);

    private final HacGroovyRunner hacGroovyRunner;
    private final HacFileOutputParser parser;
    private final ObjectMapper mapper;

    public List<SimulatorTypeResponse> types() {
        return List.of(
                type("XML_SALES", "XML Sales", "xml", "Dummy consignments or ORDER_CODE", false),
                type("XML_REFUND", "XML Refund", "xml", "At least one cancellation, or a real order with returns", true),
                type("TXT_SALES", "TXT Sales", "txt", "Dummy consignments or ORDER_CODE", false),
                type("TXT_REFUND", "TXT Refund", "txt", "At least one cancellation, or a real order with returns", true),
                type("SDR", "Sales Disbursement Report", "csv", "Same Hybris CagReportType as /salesDisbursementReport", false),
                type("MSR", "Master Sales Report", "csv", "salesReportDataConverter / master_sales_report", false)
        );
    }

    public SimulatorResponse preview(SimulatorRequest request) {
        SimulatorRequest safe = request == null ? new SimulatorRequest() : request;
        List<String> outputs = normalizeOutputs(safe.getOutputs());
        validate(safe, outputs);
        String script = render(safe, outputs);
        return SimulatorResponse.builder()
                .ok(true)
                .env(env(safe))
                .hacUrl(hacGroovyRunner.resolveHacUrl(env(safe), safe.getHacUrl()))
                .orderCode(safe.getOrderCode())
                .dummy(!StringUtils.hasText(safe.getOrderCode()))
                .mode(StringUtils.hasText(safe.getOrderCode()) ? "real-order" : "dummy-unsaved")
                .outputs(outputs)
                .files(List.of())
                .breakdown(List.of())
                .script(script)
                .build();
    }

    public SimulatorResponse run(SimulatorRequest request) {
        SimulatorRequest safe = request == null ? new SimulatorRequest() : request;
        List<String> outputs = normalizeOutputs(safe.getOutputs());
        validate(safe, outputs);
        String script = render(safe, outputs);
        String hacUrl = hacGroovyRunner.resolveHacUrl(env(safe), safe.getHacUrl());
        log.info("Simulator run env={} dummy={} outputs={}", env(safe), !StringUtils.hasText(safe.getOrderCode()), outputs);
        try {
            String output = hacGroovyRunner.execute(HacGroovyRunner.Run.builder()
                    .env(env(safe))
                    .hacUrl(safe.getHacUrl())
                    .username(safe.getHacUsername())
                    .password(safe.getHacPassword())
                    .script(script)
                    .commit(false)
                    .headless(safe.isHeadless())
                    .timeoutSeconds(240)
                    .build());
            List<HacFilePayload> files = parser.parse(output);
            return SimulatorResponse.builder()
                    .ok(true)
                    .env(env(safe))
                    .hacUrl(hacUrl)
                    .orderCode(safe.getOrderCode())
                    .dummy(!StringUtils.hasText(safe.getOrderCode()))
                    .mode(StringUtils.hasText(safe.getOrderCode()) ? "real-order" : "dummy-unsaved")
                    .outputs(outputs)
                    .files(files)
                    .breakdown(parseBreakdown(output))
                    .reconciliation(parseBlock(RECON, output))
                    .script(script)
                    .output(output)
                    .build();
        } catch (Exception ex) {
            log.error("Simulator run failed: {}", ex.getMessage(), ex);
            return SimulatorResponse.builder()
                    .ok(false)
                    .env(env(safe))
                    .hacUrl(hacUrl)
                    .dummy(!StringUtils.hasText(safe.getOrderCode()))
                    .outputs(outputs)
                    .files(List.of())
                    .breakdown(List.of())
                    .script(script)
                    .error(ex.getMessage())
                    .build();
        }
    }

    void validate(SimulatorRequest request, List<String> outputs) {
        if (outputs.isEmpty()) {
            throw new IllegalArgumentException("Select at least one output type.");
        }
        boolean dummy = !StringUtils.hasText(request.getOrderCode());
        if (dummy && !StringUtils.hasText(request.getUserUid())) {
            throw new IllegalArgumentException("USER_UID is required for a dummy simulation.");
        }
        if (dummy) {
            if (request.getConsignments() == null || request.getConsignments().isEmpty()) {
                throw new IllegalArgumentException("Add at least one checkout type / consignment.");
            }
            int index = 0;
            for (SimulatorConsignmentInput consignment : request.getConsignments()) {
                index++;
                String type = consignment.getCheckoutType() == null ? "" : consignment.getCheckoutType().trim().toUpperCase(Locale.ROOT);
                if (!CHECKOUT.contains(type)) {
                    throw new IllegalArgumentException("Consignment " + index + ": checkout type is mandatory (DEPARTURE, ARRIVAL, LANDSIDE, HOMEDELIVERYTRAVELLER, HOMEDELIVERYNONTRAVELLER).");
                }
                if (consignment.getProducts() == null || consignment.getProducts().isEmpty()) {
                    throw new IllegalArgumentException("Consignment " + index + " (" + type + "): add at least one product after checkout type.");
                }
                boolean airside = "DEPARTURE".equals(type) || "ARRIVAL".equals(type) || "HOMEDELIVERYTRAVELLER".equals(type);
                if (airside && !StringUtils.hasText(consignment.getFlightNumber())) {
                    throw new IllegalArgumentException("Consignment " + index + " (" + type + "): flight number is required.");
                }
                for (SimulatorProductInput product : consignment.getProducts()) {
                    if (!StringUtils.hasText(product.getCode())) {
                        throw new IllegalArgumentException("Consignment " + index + ": product code is required.");
                    }
                    if (product.getQty() < 1) {
                        throw new IllegalArgumentException("Consignment " + index + " product " + product.getCode() + ": quantity must be at least 1.");
                    }
                }
            }
        }
        boolean wantsRefund = outputs.stream().anyMatch(item -> item.endsWith("REFUND"));
        if (dummy && wantsRefund && (request.getCancellations() == null || request.getCancellations().isEmpty())) {
            throw new IllegalArgumentException("XML/TXT Refund needs at least one cancellation (source + full/partial + quantity).");
        }
        int cancelIndex = 0;
        for (SimulatorCancellationInput cancellation : request.getCancellations() == null ? List.<SimulatorCancellationInput>of() : request.getCancellations()) {
            cancelIndex++;
            String source = cancellation.getSource() == null ? "" : cancellation.getSource().trim().toUpperCase(Locale.ROOT);
            if (!SOURCES.contains(source)) {
                throw new IllegalArgumentException("Cancellation " + cancelIndex + ": source must be SAP, MIRAKL, or CS.");
            }
            String mode = cancellation.getMode() == null ? "full" : cancellation.getMode().trim().toLowerCase(Locale.ROOT);
            if (!"full".equals(mode) && !"partial".equals(mode)) {
                throw new IllegalArgumentException("Cancellation " + cancelIndex + ": mode must be full or partial.");
            }
            if ("partial".equals(mode) && (cancellation.getLines() == null || cancellation.getLines().isEmpty())) {
                throw new IllegalArgumentException("Cancellation " + cancelIndex + ": partial cancel needs line quantities.");
            }
        }
    }

    List<String> normalizeOutputs(List<String> outputs) {
        if (outputs == null || outputs.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> clean = new LinkedHashSet<>();
        for (String raw : outputs) {
            if (!StringUtils.hasText(raw)) {
                continue;
            }
            String token = raw.trim().toUpperCase(Locale.ROOT).replace(' ', '_');
            if (!OUTPUTS.contains(token)) {
                throw new IllegalArgumentException("Unknown output type: " + raw);
            }
            clean.add(token);
        }
        return new ArrayList<>(clean);
    }

    String render(SimulatorRequest request, List<String> outputs) {
        try {
            request.setOutputs(outputs);
            String json = mapper.writeValueAsString(request);
            String b64 = Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
            return load().replace("__SIM_JSON_B64__", b64);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Could not encode simulator input: " + ex.getMessage());
        }
    }

    List<SimulatorBreakdownRow> parseBreakdown(String output) {
        String json = parseBlock(BREAKDOWN, output);
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return mapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private String parseBlock(Pattern pattern, String output) {
        if (!StringUtils.hasText(output)) {
            return "";
        }
        Matcher matcher = pattern.matcher(output);
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    private String load() {
        try (var in = new ClassPathResource("hac/simulator.groovy").getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new RuntimeException("Could not load hac/simulator.groovy", ex);
        }
    }

    private String env(SimulatorRequest request) {
        if (!StringUtils.hasText(request.getEnv())) {
            return "local";
        }
        return request.getEnv().trim().toLowerCase(Locale.ROOT);
    }

    private static SimulatorTypeResponse type(String id, String label, String format, String needs, boolean refund) {
        return SimulatorTypeResponse.builder()
                .id(id)
                .label(label)
                .format(format)
                .needs(needs)
                .refund(refund)
                .build();
    }
}
