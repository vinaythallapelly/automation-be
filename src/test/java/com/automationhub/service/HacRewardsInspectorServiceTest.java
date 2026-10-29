package com.automationhub.service;

import com.automationhub.dto.HacRewardsInspectorRequest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HacRewardsInspectorServiceTest {

    private final HacRewardsInspectorService service = new HacRewardsInspectorService(null, new HacInspectorOutputParser(), null, null);

    @Test
    void lookupIsRequired() {
        assertThrows(IllegalArgumentException.class, () -> service.run(null));
    }

    @Test
    void hacRunsWhenCardIsMissing() {
        assertTrue(HacRewardsInspectorService.needsHac("v9vi199@gmail.com", "", ""));
        assertTrue(HacRewardsInspectorService.needsHac("", "81af", ""));
        assertFalse(HacRewardsInspectorService.needsHac("a@b.com", "81af", "0000200101213305353"));
    }

    @Test
    void scriptStillEmbedsLookup() {
        HacRewardsInspectorRequest request = new HacRewardsInspectorRequest();
        request.setEmail("v9vi199@gmail.com");
        String script = service.loadScript(request);
        assertTrue(script.contains("v9vi199@gmail.com"));
        assertTrue(script.contains("ciamUID"));
    }
}
