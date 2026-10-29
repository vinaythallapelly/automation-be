package com.automationhub.commerce;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class OccDeliveryPayloadsTest {

    @Test
    void oneRequestedModeKeepsEveryLiveShippingOption() {
        Map<String, Object> standardLive = row("STANDARD", "REGULAR", "2026-11-05T00:00:00", null);
        Map<String, Object> expressLive = row("EXPRESS", "NEXTDAY", "2026-11-02T00:00:00", "SLOT1");
        Map<String, Object> standardPick = row("STANDARD", "PRIORITY", "2026-11-06T00:00:00", null);

        List<Map<String, Object>> merged = OccDeliveryPayloads.unionShippingOptions(
                List.of(standardPick),
                List.of(standardLive, expressLive));

        assertEquals(2, merged.size());
        assertEquals("STANDARD", merged.get(0).get("code"));
        assertSame(standardPick, merged.get(0));
        assertEquals("EXPRESS", merged.get(1).get("code"));
        assertSame(expressLive, merged.get(1));
    }

    @Test
    void emptyRequestUsesEveryLiveShippingOption() {
        List<Map<String, Object>> live = List.of(
                row("STANDARD", "REGULAR", "2026-11-05T00:00:00", null),
                row("EXPRESS", "NEXTDAY", "2026-11-02T00:00:00", "SLOT1"));
        List<Map<String, Object>> merged = OccDeliveryPayloads.unionShippingOptions(List.of(), live);
        assertEquals(2, merged.size());
        assertEquals("STANDARD", merged.get(0).get("code"));
        assertEquals("EXPRESS", merged.get(1).get("code"));
    }

    private static Map<String, Object> row(String shipping, String detail, String date, String slot) {
        Map<String, Object> deliveryDetail = new LinkedHashMap<>();
        deliveryDetail.put("code", detail);
        deliveryDetail.put("deliveryDate", date);
        if (slot != null) {
            deliveryDetail.put("deliverySlot", slot);
        }
        Map<String, Object> option = new LinkedHashMap<>();
        option.put("code", shipping);
        option.put("deliveryDetail", deliveryDetail);
        return option;
    }
}
