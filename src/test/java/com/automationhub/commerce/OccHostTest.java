package com.automationhub.commerce;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OccHostTest {

    @Test
    void hacHostIsNotOcc() {
        assertFalse(OccHost.isOcc("https://sb-commerce-dev.ishopchangi.com"));
        assertFalse(OccHost.isOcc("https://sb-commerce-dev.ishopchangi.com/hac"));
        assertTrue(OccHost.isOcc("https://api-sap-dev.ishopchangi.com"));
        assertTrue(OccHost.isOcc("https://localhost:9002"));
    }

    @Test
    void healSitHacHostBackToOcc() {
        assertEquals(
                "https://api-sap-dev.ishopchangi.com",
                OccHost.heal("sit", "https://sb-commerce-dev.ishopchangi.com"));
    }
}
