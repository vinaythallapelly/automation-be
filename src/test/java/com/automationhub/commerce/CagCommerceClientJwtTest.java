package com.automationhub.commerce;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CagCommerceClientJwtTest {

    @Test
    void looksLikeJwtRequiresThreeSegments() {
        assertTrue(CagCommerceClient.looksLikeJwt("eyJhbGciOiJIUzI1NiJ9.eyJjbGllbnRfaWQiOiJjYWcifQ.sig"));
        assertTrue(CagCommerceClient.looksLikeJwt("Bearer eyJhbGciOiJIUzI1NiJ9.eyJjbGllbnRfaWQiOiJjYWcifQ.sig"));
        assertFalse(CagCommerceClient.looksLikeJwt(""));
        assertFalse(CagCommerceClient.looksLikeJwt("not-a-jwt"));
        assertFalse(CagCommerceClient.looksLikeJwt("a.b"));
        assertFalse(CagCommerceClient.looksLikeJwt("a.b.c.d.e"));
    }
}
