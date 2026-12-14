package com.automationhub.saputilities.orders;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HacOrderExportServiceTest {

    private final HacOrderExportService service = new HacOrderExportService(null);

    @Test
    void parseCommaSeparatedCodes() {
        assertEquals(
                List.of("S2610080001", "C2610080006", "C2610080007"),
                service.parseOrderCodes("S2610080001, C2610080006\nC2610080007,S2610080001"));
    }

    @Test
    void rejectInvalidAndTooManyCodes() {
        assertThrows(IllegalArgumentException.class, () -> service.parseOrderCodes("bad/code"));
        assertThrows(IllegalArgumentException.class, () -> service.parseOrderCodes(""));
        StringBuilder bulk = new StringBuilder();
        for (int i = 1; i <= 16; i++) {
            if (i > 1) {
                bulk.append(',');
            }
            bulk.append("C").append(i);
        }
        assertThrows(IllegalArgumentException.class, () -> service.parseOrderCodes(bulk.toString()));
    }

    @Test
    void parseExportJson() {
        String output = """
                log
                ###BEGIN_EXPORT###
                {"orderCount":1,"orders":[{"code":"S1","amounts":{"totalPrice":10}}]}
                ###END_EXPORT###
                """;
        Map<String, Object> snapshot = service.parse(output);
        assertEquals(1, snapshot.get("orderCount"));
        assertTrue(snapshot.get("orders") instanceof List);
        assertEquals(null, service.errorOf(snapshot, output));
    }

    @Test
    void groovyFailureIsError() {
        String output = "Script execution has failed [reason: groovy.lang.MissingPropertyException: foo]";
        assertTrue(service.errorOf(service.parse(output), output).contains("MissingPropertyException"));
    }
}
