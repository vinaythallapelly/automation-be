package com.automationhub.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrexUtilitiesServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void refundQueryStaysValidJsonAfterBodySubstitution() throws Exception {
        TrexUtilitiesService service = newService();
        String body = """
                {"refunds":[{"orderLineId":"AS2609300001-uid-3022-A-1","amount":1.5,"quantity":1,"shippingAmount":0,"reasonCode":"34","currencyIsoCode":"SGD"}]}
                """;
        String http = service.buildHttpBody(TrexUtilitiesService.INITIATE_REFUND_QUERY, body);
        JsonNode root = new ObjectMapper().readTree(http);
        assertTrue(root.has("query"));
        String query = root.get("query").asText();
        assertTrue(query.contains("ecsIntegrationsCreateRefund"));
        assertTrue(query.contains("AS2609300001-uid-3022-A-1"));
        assertTrue(query.contains("refunds"));
    }

    @Test
    void defaultTargetFollowsHubEnv() {
        TrexUtilitiesService service = newService();
        assertEquals("dev", service.defaultTarget("local"));
        assertEquals("dev", service.defaultTarget("sit"));
        assertEquals("uat", service.defaultTarget("uat"));
        assertEquals("local", service.hacEnvForTarget("dev", "local"));
        assertEquals("uat", service.hacEnvForTarget("uat", "local"));
        assertEquals("local", service.hacEnvForTarget("dev", "uat"));
    }

    private TrexUtilitiesService newService() {
        return new TrexUtilitiesService(
                new ObjectMapper(),
                null,
                null,
                tempDir.resolve("saved-apis.json").toString(),
                "https://apis-dev.ishopchangi.com/graphql",
                "https://apis-uat.ishopchangi.com/graphql"
        );
    }
}
