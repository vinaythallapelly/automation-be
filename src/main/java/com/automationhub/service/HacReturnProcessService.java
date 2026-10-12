package com.automationhub.service;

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
public class HacReturnProcessService {

    private static final Pattern BLOCK = Pattern.compile(
            "###BEGIN_RETURN_PROCESS###\\s*(.*?)\\s*###END_RETURN_PROCESS###",
            Pattern.DOTALL);

    private static final List<HacReturnProcessAction> V4_ACTIONS = List.of(
            action("updateOrderStatus", "Update order status"),
            action("calculateRefundAmount", "Calculate refund amount"),
            action("updateMiddlewareOrderStatus", "Update middleware order status"),
            action("createCancellationSlip", "Create cancellation slip"),
            action("updateCancellationSlip", "Update cancellation slip"),
            action("initiateOMSRefund", "Initiate OMS / TREX refund"),
            action("updateReturnSlip", "Update return slip"),
            action("generateReturnDeliveryAckSlip", "Generate return delivery ACK slip"),
            action("updateOMSReceipts", "Update OMS receipts"),
            action("updateMiddlewareOrderRevision", "Update middleware order revision"),
            action("cagCancelOrderInMiddleware", "Cancel order in middleware"),
            action("cagInitiatedOrderCancelEmail", "Initiated order cancel email"),
            action("initiateMerchantEmail", "Merchant cancel email"),
            action("cagSaveReturnPosOrder", "Save return POS order"),
            action("sendCancellationEmail", "Send cancellation email"),
            action("customerOrderCancellation", "Customer order cancellation"),
            action("orderCancellationRefundNotificationToCSOs", "Refund notification to CSOs"),
            action("cagWaitForRefundInitiation", "Wait-for-refund decision"),
            wait("waitFor_refundInitiation", "Wait: refund initiation event", "_InitiateRefund"),
            action("updateOrderStatusForRefund", "Update order status (refund)"),
            action("updateMiddlewareOrderStatusForRefund", "Update middleware status (refund)"),
            action("cagConfirmOMSRefund", "Confirm OMS / TREX refund"),
            action("cagReviseOrderInMiddleware", "Revise order in middleware"),
            action("cagSubmitRefundToCM", "Submit refund to CM"),
            action("voidOrRefundSkyTraxVoucher", "Void / refund SkyTrax voucher"),
            action("voidCRPoints", "Void CR points"),
            action("refundCrPoints", "Refund CR points"),
            action("publishRules", "Publish CR rules"),
            action("orderRefundEmail", "Order refunded email"),
            action("releaseCouponRedemption", "Release coupon redemption"),
            action("captureRefund", "Capture refund"),
            wait("waitForPaymentStatus", "Wait: payment status event", "_InitiateCaptureRefund"),
            action("voidPayment", "Void payment"),
            action("refundPayment", "Refund payment"),
            action("updateConsignmentProcess", "Update consignment process"),
            action("sendReturnRequestToNEC", "Send return request to NEC (LMS XML)")
    );

    private final HacGroovyRunner hacGroovyRunner;
    private final ObjectMapper objectMapper;

    public static final String V4_DEFINITION = "cag-return-process-v4";

    public List<HacReturnProcessAction> actions() {
        return V4_ACTIONS;
    }

    public HacReturnProcessResponse listFailed(HacReturnProcessRequest request) {
        HacReturnProcessRequest safe = request == null ? new HacReturnProcessRequest() : request;
        int max = safe.getMaxResults() == null || safe.getMaxResults() <= 0 ? 40 : Math.min(safe.getMaxResults(), 50);
        String script = load("hac/return-process-failed.groovy")
                .replace("__MAX__", String.valueOf(max));
        return run(safe, script, false, 90);
    }

    /**
     * Same as Return process "Start next": the node after the failed v4 action,
     * skipping wait nodes so the scheduler never sits on a wait event.
     */
    public String nextActionAfterFailure(String lastActionId, List<String> currentNodes) {
        String failed = StringUtils.hasText(lastActionId) ? lastActionId.trim() : firstNode(currentNodes);
        if (!StringUtils.hasText(failed)) {
            return null;
        }
        String next = nextId(failed);
        int guard = 0;
        while (StringUtils.hasText(next) && isWait(next) && guard++ < V4_ACTIONS.size()) {
            next = nextId(next);
        }
        return StringUtils.hasText(next) && !isWait(next) ? next : null;
    }

    public HacReturnProcessResponse lookup(HacReturnProcessRequest request) {
        HacReturnProcessRequest safe = request == null ? new HacReturnProcessRequest() : request;
        if (!StringUtils.hasText(safe.getOrderCode())) {
            throw new IllegalArgumentException("Order / return request / process code is required.");
        }
        String script = load("hac/return-process-lookup.groovy")
                .replace("__ORDER_CODE__", escape(safe.getOrderCode().trim()));
        return run(safe, script, false, 90);
    }

    public HacReturnProcessResponse restart(HacReturnProcessRequest request) {
        HacReturnProcessRequest safe = request == null ? new HacReturnProcessRequest() : request;
        if (!StringUtils.hasText(safe.getProcessCode())) {
            throw new IllegalArgumentException("Return process code is required.");
        }
        if (!StringUtils.hasText(safe.getActionId())) {
            throw new IllegalArgumentException("Action id is required.");
        }
        HacReturnProcessAction node = requireAction(safe.getActionId().trim());
        String script = load("hac/return-process-restart.groovy")
                .replace("__PROCESS_CODE__", escape(safe.getProcessCode().trim()))
                .replace("__ACTION_ID__", escape(node.getId()))
                .replace("__NODE_TYPE__", escape(node.getType()));
        return run(safe, script, true, 120);
    }

    private HacReturnProcessResponse run(HacReturnProcessRequest request, String script, boolean commit, int timeout) {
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
            return HacReturnProcessResponse.builder()
                    .ok(error == null)
                    .env(env)
                    .hacUrl(hacUrl)
                    .commit(commit)
                    .script(script)
                    .output(output)
                    .snapshot(error == null ? snapshot : Map.of())
                    .actions(V4_ACTIONS)
                    .error(error)
                    .build();
        } catch (Exception exception) {
            log.error("Return process HAC failed: {}", exception.getMessage(), exception);
            return HacReturnProcessResponse.builder()
                    .ok(false)
                    .env(env)
                    .hacUrl(hacUrl)
                    .commit(commit)
                    .script(script)
                    .error(exception.getMessage())
                    .actions(V4_ACTIONS)
                    .build();
        }
    }

    private HacReturnProcessAction requireAction(String actionId) {
        return V4_ACTIONS.stream()
                .filter(action -> actionId.equals(action.getId()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown cag-return-process-v4 node: " + actionId));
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
            throw new IllegalArgumentException("Return process JSON could not be parsed: " + exception.getMessage());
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
        return "Return process dump was empty. See HAC log.";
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

    private String nextId(String actionId) {
        return V4_ACTIONS.stream()
                .filter(action -> actionId.equals(action.getId()))
                .map(HacReturnProcessAction::getNextId)
                .filter(StringUtils::hasText)
                .findFirst()
                .orElse(null);
    }

    private boolean isWait(String actionId) {
        return V4_ACTIONS.stream()
                .anyMatch(action -> actionId.equals(action.getId()) && "wait".equals(action.getType()));
    }

    private static String firstNode(List<String> currentNodes) {
        if (currentNodes == null) {
            return null;
        }
        return currentNodes.stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                .findFirst()
                .orElse(null);
    }

    private static HacReturnProcessAction action(String id, String label) {
        return HacReturnProcessAction.builder().id(id).type("action").label(label).build();
    }

    private static HacReturnProcessAction wait(String id, String label, String eventSuffix) {
        return HacReturnProcessAction.builder().id(id).type("wait").label(label).eventSuffix(eventSuffix).build();
    }

    static {
        List<HacReturnProcessAction> linked = new ArrayList<>(V4_ACTIONS);
        for (int i = 0; i < linked.size(); i++) {
            if (i + 1 < linked.size()) {
                linked.get(i).setNextId(linked.get(i + 1).getId());
            }
        }
    }
}
