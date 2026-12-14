package com.automationhub.saputilities.orders;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HacOrderBreakdownServiceTest {

    private final HacOrderBreakdownService service = new HacOrderBreakdownService(null);

    @Test
    void parseBreakdownJson() {
        String output = """
                log line
                ###BEGIN_BREAKDOWN###
                {"code":"C1","orderOk":true,"lines":[{"entryNumber":0}]}
                ###END_BREAKDOWN###
                """;
        Map<String, Object> snapshot = service.parse(output);
        assertEquals("C1", snapshot.get("code"));
        assertTrue(snapshot.get("lines") instanceof List);
        assertEquals(null, service.errorOf(snapshot, output));
    }

    @Test
    void groovyStackWithoutDumpIsError() {
        String output = """
                Script execution has failed [reason: groovy.lang.MissingPropertyException: No such property: totalBcrsDeposit]
                """;
        Map<String, Object> snapshot = service.parse(output);
        assertTrue(snapshot.isEmpty());
        assertTrue(service.errorOf(snapshot, output).contains("MissingPropertyException"));
    }
}
