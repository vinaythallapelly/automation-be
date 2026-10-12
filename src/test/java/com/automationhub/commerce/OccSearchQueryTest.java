package com.automationhub.commerce;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OccSearchQueryTest {

    @Test
    void electronicsL3IncludesL1Path() {
        String sent = "::cagCollectionPoint:HOMEDELIVERYTRAVELLER:cagCollectionPoint:ARRIVAL:cagCollectionPoint:DEPARTURE"
                + ":cagCategory:/electronics/audio/audio-earphones";
        assertEquals(
                "::cagCollectionPoint:HOMEDELIVERYTRAVELLER:cagCollectionPoint:ARRIVAL:cagCollectionPoint:DEPARTURE"
                        + ":cagCategory:/electronics:cagCategory:/electronics/audio/audio-earphones",
                OccSearchQuery.normalize(sent));
    }

    @Test
    void haircareL3IncludesBeautyL1() {
        String sent = "::cagCollectionPoint:HOMEDELIVERYTRAVELLER:cagCollectionPoint:ARRIVAL:cagCollectionPoint:DEPARTURE"
                + ":cagCategory:/beauty/body-haircare/beauty-haircare";
        assertEquals(
                "::cagCollectionPoint:HOMEDELIVERYTRAVELLER:cagCollectionPoint:ARRIVAL:cagCollectionPoint:DEPARTURE"
                        + ":cagCategory:/beauty:cagCategory:/beauty/body-haircare/beauty-haircare",
                OccSearchQuery.normalize(sent));
    }

    @Test
    void alreadyHasL1AndLeafStaysStable() {
        String uat = "::cagCollectionPoint:HOMEDELIVERYTRAVELLER:cagCollectionPoint:ARRIVAL:cagCollectionPoint:DEPARTURE"
                + ":cagCategory:/electronics:cagCategory:/electronics/audio/audio-earphones";
        assertEquals(uat, OccSearchQuery.normalize(uat));
    }

    @Test
    void addsLeadingSlashWhenCodeOnly() {
        assertEquals(
                "::cagCollectionPoint:ARRIVAL:cagCategory:/beauty",
                OccSearchQuery.normalize("::cagCollectionPoint:ARRIVAL:cagCategory:beauty"));
    }
}
