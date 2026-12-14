package com.automationhub.saputilities.orders;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HacInspectorOutputParserTest {

    private final HacInspectorOutputParser parser = new HacInspectorOutputParser();

    @Test
    void parseSnapshotJson() {
        String output = """
                log line
                ###BEGIN_INSPECTOR###
                {"code":"C1","consignments":[{"code":"NC1"}],"returns":[]}
                ###END_INSPECTOR###
                """;
        Map<String, Object> snapshot = parser.parse(output);
        assertEquals("C1", snapshot.get("code"));
        assertTrue(snapshot.get("consignments") instanceof List);
        assertEquals(1, ((List<?>) snapshot.get("consignments")).size());
        assertEquals(null, parser.errorOf(snapshot, output));
    }

    @Test
    void rewardsDumpWithUidIsSuccess() {
        String output = """
                ###BEGIN_INSPECTOR###
                {"uid":"v9vi199@gmail.com","ciamUID":"81af","crPoints":{"currentTier":"PLATINUM"}}
                ###END_INSPECTOR###
                """;
        Map<String, Object> snapshot = parser.parse(output);
        assertEquals("v9vi199@gmail.com", snapshot.get("uid"));
        assertEquals(null, parser.errorOf(snapshot, output));
    }

    @Test
    void atlasDumpWithoutHybrisUidIsSuccess() {
        String output = """
                ###BEGIN_INSPECTOR###
                {"ciamUID":"81af","atlas":{"bean":"atlasIntegrationService","calls":[]}}
                ###END_INSPECTOR###
                """;
        assertEquals(null, parser.errorOf(parser.parse(output), output));
    }

    @Test
    void groovyStackWithoutDumpIsError() {
        String output = """
                === STACK ===
                Script execution has failed [reason: groovy.lang.MissingPropertyException: No such property: phone for class: de.hybris.platform.core.model.user.AddressModel]
                """;
        Map<String, Object> snapshot = parser.parse(output);
        assertTrue(snapshot.isEmpty());
        assertTrue(parser.errorOf(snapshot, output).contains("MissingPropertyException"));
    }
}
