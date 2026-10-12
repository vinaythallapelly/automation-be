package com.automationhub.service;

import com.automationhub.dto.HacProcessCatalog;
import com.automationhub.dto.HacReturnProcessAction;
import com.automationhub.dto.HacReturnProcessRequest;
import com.automationhub.dto.HacReturnProcessResponse;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class HacConsignmentProcessService {

    public static final String TRAVELLER_V4 = "cag-consignment-process-v4";
    public static final String NON_TRAVELLER_HD_V6 = "cag-hd-consignment-process-v6";

    private static final Pattern BLOCK = Pattern.compile(
            "###BEGIN_CONSIGNMENT_PROCESS###\\s*(.*?)\\s*###END_CONSIGNMENT_PROCESS###",
            Pattern.DOTALL);

    private static final List<HacReturnProcessAction> TRAVELLER_ACTIONS = link(List.of(
            action("sendConsignmentToMD", "Send consignment to middleware"),
            wait("waitForInitialWebHook", "Wait: InitialWebHook (createMiraklOrder)", "_InitialWebHook"),
            action("cagSendConsignmentToOMS", "Send consignment to OMS / TREX"),
            action("createOMSOrderReceipts", "Create OMS order receipts"),
            action("triggerEmailsToTenant", "Trigger emails to tenant"),
            action("sendConsignmentToNEC", "Send consignment to NEC (LMS XML)"),
            wait("waitForOMSStatusUpdate", "Wait: OMS status update", "_OMSStatusUpdateEvent"),
            action("updateShippedConsignments", "Update shipped consignments"),
            action("createArrivalOrderReceipts", "Create arrival order receipts"),
            action("createDeliveryOrderReceipts", "Create delivery order receipts"),
            action("updateReadyForCollectionConsignments", "Update ready for collection"),
            action("generateDeliveryAckSlip", "Generate delivery ACK slip"),
            action("updateCollectedByCustomerConsignments", "Update collected by customer"),
            action("consignmentProcessEnd", "Consignment process end")
    ));

    private static final List<HacReturnProcessAction> NON_TRAVELLER_ACTIONS = link(List.of(
            action("sendConsignmentToMD", "Send consignment to middleware"),
            wait("waitForInitialWebHook", "Wait: InitialWebHook (createMiraklOrder)", "_InitialWebHook"),
            action("cagSendConsignmentToOMS", "Send consignment to OMS / TREX"),
            action("createOMSOrderReceipts", "Create OMS order receipts"),
            action("triggerEmailsToTenant", "Trigger emails to tenant"),
            action("sendConsignmentToNEC", "Send consignment to NEC (LMS XML)"),
            action("afterPOS", "Branch by shipment type after POS"),
            wait("waitForOMSStatusUpdate", "Wait: OMS status update", "_OMSStatusUpdateEvent"),
            wait("waitForOMSPickupConfirm", "Wait: 3PL pickup confirm", "_Update3PLPartner"),
            action("createShipmentInMD", "Create shipment in middleware"),
            action("afterShipmentConfirmed", "Branch after shipment confirmed"),
            action("updateShippedConsignments", "Update shipped consignments"),
            action("updateShippedStatusToMD", "Update shipped status to middleware"),
            action("afterMDShipped", "Branch after MD shipped"),
            action("createArrivalOrderReceipts", "Create arrival order receipts"),
            wait("waitForTrackingDetails", "Wait: tracking details", "_SendShippedMail"),
            action("updateShippedStatusToOMS", "Update shipped status to OMS"),
            action("sendShippedEmailToCustomer", "Send shipped email"),
            action("afterSendShippedEmail", "Branch after shipped email"),
            action("updateReadyForCollectionConsignments", "Update ready for collection"),
            action("generateDeliveryAckSlip", "Generate delivery ACK slip"),
            wait("waitFor3PLSubmitWebHookFromMD", "Wait: 3PL submit webhook", "_Update3PLPartner"),
            wait("waitForDeliveredUpdate", "Wait: delivered (MoF)", "_Delivered"),
            wait("waitFor3PLTrackingUpdate", "Wait: 3PL tracking / delivered", "_Delivered"),
            action("updateDeliveredStatus", "Update delivered status"),
            action("createDeliveryOrderReceipts", "Create delivery order receipts"),
            action("updateCollectedByCustomerConsignments", "Update collected by customer"),
            action("consignmentProcessEnd", "Consignment process end")
    ));

    private final HacGroovyRunner hacGroovyRunner;
    private final ObjectMapper objectMapper;

    public List<HacProcessCatalog> catalogs() {
        return List.of(
                HacProcessCatalog.builder()
                        .id(TRAVELLER_V4)
                        .kind("traveller")
                        .label("Traveller — " + TRAVELLER_V4)
                        .actions(TRAVELLER_ACTIONS)
                        .build(),
                HacProcessCatalog.builder()
                        .id(NON_TRAVELLER_HD_V6)
                        .kind("non-traveller")
                        .label("Non-traveller HD — " + NON_TRAVELLER_HD_V6)
                        .actions(NON_TRAVELLER_ACTIONS)
                        .build()
        );
    }

    public List<HacReturnProcessAction> actionsFor(String definition) {
        String value = definition == null ? "" : definition.toLowerCase(Locale.ROOT);
        if (value.contains("hd-consignment")) {
            return NON_TRAVELLER_ACTIONS;
        }
        return TRAVELLER_ACTIONS;
    }

    public HacReturnProcessResponse lookup(HacReturnProcessRequest request) {
        HacReturnProcessRequest safe = request == null ? new HacReturnProcessRequest() : request;
        if (!StringUtils.hasText(safe.getOrderCode())) {
            throw new IllegalArgumentException("Order / consignment / process code is required.");
        }
        String script = load("hac/consignment-process-lookup.groovy")
                .replace("__ORDER_CODE__", escape(safe.getOrderCode().trim()));
        return run(safe, script, false, 90);
    }

    public HacReturnProcessResponse restart(HacReturnProcessRequest request) {
        HacReturnProcessRequest safe = request == null ? new HacReturnProcessRequest() : request;
        if (!StringUtils.hasText(safe.getProcessCode())) {
            throw new IllegalArgumentException("Consignment process code is required.");
        }
        if (!StringUtils.hasText(safe.getActionId())) {
            throw new IllegalArgumentException("Action id is required.");
        }
        String actionId = safe.getActionId().trim();
        HacReturnProcessAction node = findAction(actionId);
        String nodeType = node != null ? node.getType() : "action";
        String script = load("hac/consignment-process-restart.groovy")
                .replace("__PROCESS_CODE__", escape(safe.getProcessCode().trim()))
                .replace("__ACTION_ID__", escape(actionId))
                .replace("__NODE_TYPE__", escape(nodeType));
        return run(safe, script, true, 120);
    }

    private HacReturnProcessResponse run(
            HacReturnProcessRequest request,
            String script,
            boolean commit,
            int timeout
    ) {
        String env = StringUtils.hasText(request.getEnv()) ? request.getEnv().trim().toLowerCase(Locale.ROOT) : "local";
        String hacUrl = hacGroovyRunner.resolveHacUrl(env, request.getHacUrl());
        try {
            String output = hacGroovyRunner.execute(HacGroovyRunner.Run.builder()
                    .env(env)
                    .hacUrl(request.getHacUrl())
                    .username(request.getHacUsername())
                    .password(request.getHacPassword())
                    .script(script)
                    .commit(commit)
                    .headless(request.isHeadless())
                    .timeoutSeconds(timeout)
                    .build());
            Map<String, Object> snapshot = parse(output);
            String error = errorOf(snapshot, output);
            String definition = definitionOf(snapshot);
            return HacReturnProcessResponse.builder()
                    .ok(error == null)
                    .env(env)
                    .hacUrl(hacUrl)
                    .commit(commit)
                    .script(script)
                    .output(output)
                    .snapshot(error == null ? snapshot : Map.of())
                    .actions(actionsFor(definition))
                    .catalogs(catalogs())
                    .error(error)
                    .build();
        } catch (Exception exception) {
            log.error("Consignment process HAC failed: {}", exception.getMessage(), exception);
            return HacReturnProcessResponse.builder()
                    .ok(false)
                    .env(env)
                    .hacUrl(hacUrl)
                    .commit(commit)
                    .script(script)
                    .error(exception.getMessage())
                    .catalogs(catalogs())
                    .build();
        }
    }

    private HacReturnProcessAction findAction(String actionId) {
        return TRAVELLER_ACTIONS.stream()
                .filter(action -> actionId.equals(action.getId()))
                .findFirst()
                .or(() -> NON_TRAVELLER_ACTIONS.stream().filter(action -> actionId.equals(action.getId())).findFirst())
                .orElse(null);
    }

    @SuppressWarnings("unchecked")
    private String definitionOf(Map<String, Object> snapshot) {
        if (snapshot == null) {
            return "";
        }
        if (snapshot.get("definition") != null) {
            return String.valueOf(snapshot.get("definition"));
        }
        Object processes = snapshot.get("processes");
        if (processes instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Map<?, ?> first) {
            Object definition = first.get("definition");
            return definition == null ? "" : String.valueOf(definition);
        }
        return "";
    }

    private Map<String, Object> parse(String output) {
        if (!StringUtils.hasText(output)) {
            return Map.of();
        }
        Matcher matcher = BLOCK.matcher(output);
        if (!matcher.find()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(matcher.group(1).trim(), new TypeReference<Map<String, Object>>() { });
        } catch (Exception exception) {
            throw new IllegalArgumentException("Consignment process JSON could not be parsed: " + exception.getMessage());
        }
    }

    private String errorOf(Map<String, Object> snapshot, String output) {
        if (snapshot != null && snapshot.get("error") != null && StringUtils.hasText(String.valueOf(snapshot.get("error")))) {
            return String.valueOf(snapshot.get("error"));
        }
        if (snapshot != null && Boolean.FALSE.equals(snapshot.get("ok")) && snapshot.get("error") != null) {
            return String.valueOf(snapshot.get("error"));
        }
        if (snapshot != null && (snapshot.get("processes") != null || Boolean.TRUE.equals(snapshot.get("ok")))) {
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
        return "Consignment process dump was empty. See HAC log.";
    }

    private String load(String path) {
        try (var in = new ClassPathResource(path).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception exception) {
            throw new RuntimeException("Could not load " + path, exception);
        }
    }

    private static String escape(String raw) {
        return raw.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static HacReturnProcessAction action(String id, String label) {
        return HacReturnProcessAction.builder().id(id).type("action").label(label).build();
    }

    private static HacReturnProcessAction wait(String id, String label, String eventSuffix) {
        return HacReturnProcessAction.builder().id(id).type("wait").label(label).eventSuffix(eventSuffix).build();
    }

    private static List<HacReturnProcessAction> link(List<HacReturnProcessAction> actions) {
        List<HacReturnProcessAction> copy = new ArrayList<>(actions);
        for (int i = 0; i < copy.size(); i++) {
            if (i + 1 < copy.size()) {
                copy.get(i).setNextId(copy.get(i + 1).getId());
            }
        }
        return copy;
    }
}
