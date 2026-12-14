package com.automationhub.commerce;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommerceRequestSelectedEntriesTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void readsSelectiveCartCheckBody() throws Exception {
        CommerceRequest request = mapper.readValue("""
                {
                  "cartId": "current",
                  "oddEntry": true,
                  "selectedEntries": [
                    {
                      "offerId": "24242",
                      "checkoutType": "DEPARTURE",
                      "pwpCode": "",
                      "oddEntry": false,
                      "staffExclusive": true
                    }
                  ]
                }
                """, CommerceRequest.class);

        assertEquals("current", request.getCartId());
        assertTrue(request.getOddEntry());
        List<Map<String, Object>> entries = request.getSelectedEntries();
        assertEquals(1, entries.size());
        assertEquals("24242", entries.get(0).get("offerId"));
        assertEquals("DEPARTURE", entries.get(0).get("checkoutType"));
        assertEquals(true, entries.get(0).get("staffExclusive"));
    }
}
