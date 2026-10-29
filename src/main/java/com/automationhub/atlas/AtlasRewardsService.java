package com.automationhub.atlas;

import com.automationhub.config.AtlasProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AtlasRewardsService {

    private final AtlasRewardsClient client;
    private final AtlasRewardsMapper mapper;
    private final AtlasProperties properties;
    private final ObjectMapper objectMapper;

    public Map<String, Object> inspect(String ciamUid, String cardNumber, String lookup) {
        String ciam = blankToNull(ciamUid);
        String card = blankToNull(cardNumber);
        String extra = blankToNull(lookup);
        if (ciam == null && extra != null && extra.contains("@")) {
            extra = null;
        }
        if (ciam == null && extra != null && extra.matches("\\d{8,}")) {
            card = extra;
            extra = null;
        }
        if (ciam == null && extra != null) {
            ciam = extra;
        }
        if (ciam == null && card == null) {
            throw new IllegalArgumentException("CIAM uid or CR card number is required.");
        }

        List<Map<String, Object>> calls = new ArrayList<>();
        Map<String, Object> cr = Map.of();
        Map<String, Object> sky = Map.of();
        String memberId = ciam;
        String resolvedCard = card;

        // CR points: Hybris getRewardsSummaryByCard — iSC + card_no. Not Portal-ACC / CIAM.
        if (StringUtils.hasText(resolvedCard)) {
            AtlasRewardsClient.Call cardCall = client.post("CR card enquiry (iSC / card_no)", cardEnquiry(resolvedCard));
            calls.add(callMap(cardCall, mapper.atlasOk(cardCall.response())));
            if (mapper.atlasOk(cardCall.response())) {
                cr = mapper.crFromCardEnquiry(cardCall.response());
                if (StringUtils.hasText(text(cr.get("memberId")))) {
                    memberId = String.valueOf(cr.get("memberId"));
                }
                if (StringUtils.hasText(text(cr.get("cardNumber")))) {
                    resolvedCard = String.valueOf(cr.get("cardNumber"));
                }
            }
        }

        String skyId = memberId != null ? memberId : "";
        String skyCard = memberId != null ? "" : (resolvedCard == null ? "" : resolvedCard);
        AtlasRewardsClient.Call skyCall = client.post("SkyTrax voucher summary (iSC / cagfunded)",
                skyTraxRequest(skyId, skyCard));
        calls.add(callMap(skyCall, mapper.atlasOk(skyCall.response())));
        if (mapper.atlasOk(skyCall.response())) {
            sky = mapper.skyTraxFromSummary(skyCall.response());
        }

        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("lookup", lookup);
        snapshot.put("ciamUID", ciam == null ? "" : ciam);
        snapshot.put("uid", memberId == null ? "" : memberId);
        snapshot.put("cardNumber", resolvedCard == null ? text(cr.get("cardNumber")) : resolvedCard);
        snapshot.put("currentTier", cr.get("currentTier"));
        snapshot.put("crPoints", cr);
        snapshot.put("skyTrax", sky);
        snapshot.put("atlas", Map.of(
                "bean", "getmyavailablerewards",
                "url", trimSlash(properties.getBaseUrl()) + properties.getPath(),
                "calls", calls
        ));
        boolean anyOk = calls.stream().anyMatch(row -> Boolean.TRUE.equals(row.get("ok")));
        if (!anyOk) {
            snapshot.put("error", "Atlas did not return a successful CR or SkyTrax enquiry.");
        }
        return snapshot;
    }

    static Map<String, Object> memberEnquiry(String memberId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("enquiry_code", "Portal-ACC");
        body.put("outlet_code", "Portal-ACC");
        body.put("member_id", memberId);
        return body;
    }

    static Map<String, Object> cardEnquiry(String cardNo) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("enquiry_code", "iSC");
        body.put("outlet_code", "iSC");
        body.put("pos_id", "iSC");
        body.put("cashier_id", "ISC");
        body.put("card_no", cardNo);
        body.put("ignore_ccn_checking", false);
        body.put("retrieve_cvc_info", true);
        body.put("retrieve_membership_info", true);
        return body;
    }

    static Map<String, Object> skyTraxRequest(String memberId, String cardNo) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("DB", "CAG");
        body.put("enquiry_code", "iSC");
        body.put("outlet_code", "iSC");
        body.put("pos_id", "iSC");
        body.put("cashier_id", "ISC");
        body.put("member_id", memberId == null ? "" : memberId);
        body.put("card_no", cardNo == null ? "" : cardNo);
        body.put("retrieve_active_vouchers", true);
        body.put("retrieve_voucher_summary", true);
        body.put("filter_by_sub_category", "cagfunded");
        body.put("page_number_active_vouchers", 1);
        body.put("page_count_active_vouchers", 9999);
        body.put("page_number_voucher_summary", 1);
        body.put("page_count_voucher_summary", 9999);
        return body;
    }

    private Map<String, Object> callMap(AtlasRewardsClient.Call call, boolean atlasOk) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("method", call.name());
        row.put("signature", "POST getmyavailablerewards");
        row.put("request", call.request());
        row.put("response", plainJson(call.response()));
        row.put("ok", call.httpOk() && atlasOk);
        row.put("durationMs", call.durationMs());
        if (!call.httpOk() || !atlasOk) {
            String message = call.error();
            if (call.response() != null && call.response().has("return_message")) {
                message = call.response().path("return_message").asText(message);
            }
            row.put("error", message);
        }
        return row;
    }

    private Object plainJson(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        return objectMapper.convertValue(node, Object.class);
    }

    private static String blankToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static String trimSlash(String url) {
        if (!StringUtils.hasText(url)) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
