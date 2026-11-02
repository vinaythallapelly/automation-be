package com.automationhub.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrexQueryBinderTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void listDocsSubstitutesPlainOrderIds() throws Exception {
        String query = "{\"query\": \"query MyQuery { ecsIntegrationsGetDocuments(queryStringParameters: \\\"{\\\\\\\"orderIds\\\\\\\":\\\\\\\"%s\\\\\\\"}\\\") { code }}\"}";
        String http = TrexQueryBinder.bind(mapper, query, "{\"orderIds\":\"S2610291034\"}");
        JsonNode root = mapper.readTree(http);
        String inner = root.get("query").asText();
        assertTrue(inner.contains("S2610291034"));
        assertTrue(!inner.contains("%s"));
    }

    @Test
    void deleteDocFillsOrderIdAndDocumentId() {
        String query = "{\"query\": \"mutation MyMutation { ecsIntegrationsDeleteDocument(queryStringParameters: \\\"{\\\\\\\"orderId\\\\\\\":\\\\\\\"%s\\\\\\\",\\\\\\\"documentId\\\\\\\":\\\\\\\"%s\\\\\\\"}\\\") { code }}\"}";
        String http = TrexQueryBinder.bind(mapper, query, "{\"orderId\":\"ORD-1\",\"documentId\":\"DOC-9\"}");
        assertTrue(http.contains("ORD-1"));
        assertTrue(http.contains("DOC-9"));
    }

    @Test
    void refundEncodesJsonBodyLikeHybris() throws Exception {
        String http = TrexQueryBinder.bind(mapper, TrexUtilitiesService.INITIATE_REFUND_QUERY,
                "{\"refunds\":[{\"orderLineId\":\"AS-A-1\",\"amount\":1.5,\"quantity\":1,\"shippingAmount\":0,\"reasonCode\":\"34\",\"currencyIsoCode\":\"SGD\"}]}");
        JsonNode root = mapper.readTree(http);
        assertTrue(root.get("query").asText().contains("ecsIntegrationsCreateRefund"));
        assertTrue(root.get("query").asText().contains("AS-A-1"));
    }

    @Test
    void lastWordBeforeSlotIsTheFieldName() {
        String template = "queryStringParameters: \\\"{\\\\\\\"orderIds\\\\\\\":\\\\\\\"%s\\\\\\\"}\\\"";
        int at = template.indexOf("%s");
        assertEquals("orderIds", TrexQueryBinder.keyBefore(template, at));
        assertTrue(!TrexQueryBinder.jsonBodySlot(template, at));
    }

    @Test
    void describeListsPlainAndJsonBodySlots() {
        var docs = TrexQueryBinder.describe(
                "{\"query\": \"query MyQuery { ecsIntegrationsGetDocuments(queryStringParameters: \\\"{\\\\\\\"orderIds\\\\\\\":\\\\\\\"%s\\\\\\\"}\\\") { code }}\"}");
        assertEquals(1, docs.size());
        assertEquals("orderIds", docs.get(0).getName());
        assertTrue(!docs.get(0).isJsonBody());

        var refund = TrexQueryBinder.describe(TrexUtilitiesService.INITIATE_REFUND_QUERY);
        assertEquals(1, refund.size());
        assertEquals("body", refund.get(0).getName());
        assertTrue(refund.get(0).isJsonBody());
    }

    @Test
    void offerExportFillsPlainFieldsInsideBodyString() throws Exception {
        String query = "{\"query\": \"query MyQuery { ecsOfferExport(body: \\\"{\\\\\\\"updatedSince\\\\\\\":\\\\\\\"%s\\\\\\\",\\\\\\\"merchantIds\\\\\\\":[%s]}\\\") { code data message }}\"}";
        var slots = TrexQueryBinder.describe(query);
        assertEquals(2, slots.size());
        assertEquals("updatedSince", slots.get(0).getName());
        assertTrue(!slots.get(0).isJsonBody());
        assertEquals("merchantIds", slots.get(1).getName());
        assertTrue(!slots.get(1).isJsonBody());

        String http = TrexQueryBinder.bind(mapper, query,
                "{\"updatedSince\":\"2026-10-29T17:30:00\",\"merchantIds\":\"\"}");
        JsonNode root = mapper.readTree(http);
        String inner = root.get("query").asText();
        assertEquals(
                "query MyQuery { ecsOfferExport(body: \"{\\\"updatedSince\\\":\\\"2026-10-29T17:30:00\\\",\\\"merchantIds\\\":[]}\") { code data message }}",
                inner);
        assertTrue(!inner.contains("%s"));
    }

    @Test
    void curlIncludesUrlKeyAndBody() {
        String curl = TrexCurl.post("https://apis-dev.ishopchangi.com/graphql", "abc-key", "{\"query\":\"q\"}");
        assertTrue(curl.contains("--request POST"));
        assertTrue(curl.contains("https://apis-dev.ishopchangi.com/graphql"));
        assertTrue(curl.contains("x-api-key: abc-key"));
        assertTrue(curl.contains("{\"query\":\"q\"}"));
    }
}
