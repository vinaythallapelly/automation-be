package com.automationhub.commerce.bcrs;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BcrsPlpSearchJsonTest {

    private static final String MP = "mp01690661";

    @Test
    void acceptsTravellerProductSearchAndIgnoresSiblingCalls() {
        assertTrue(BcrsPlpSearchJson.isProductResultsUrl(
                "https://uat2.ishopchangi.com/bin/cagcommerce/webservices/v2/cag/products/search.json"
                        + "?query=mp01690661::cagCollectionPoint:HOMEDELIVERYTRAVELLER",
                MP));
        assertTrue(BcrsPlpSearchJson.isProductResultsUrl(
                "https://uat2.ishopchangi.com/bin/cagcommerce/webservices/v2/cag/products/search.json"
                        + "?pageSize=0&query=mp01690661::cagCollectionPoint:HOMEDELIVERYNONTRAVELLER",
                MP));
        assertFalse(BcrsPlpSearchJson.isProductResultsUrl(
                "https://uat2.ishopchangi.com/bin/cagcommerce/webservices/v2/search.json?term=mp01690661&lang=en",
                MP));
        assertFalse(BcrsPlpSearchJson.isProductResultsUrl(
                "https://uat2.ishopchangi.com/bin/cagcommerce/webservices/v2/cag/products/search.json"
                        + "?query=:popularity:seller:2006&excludeProducts=mp01690661",
                MP));
        assertFalse(BcrsPlpSearchJson.isProductResultsUrl(
                "https://uat2.ishopchangi.com/rest/v2/cag/products/search?query=mp01690661",
                MP));
    }

    @Test
    void prefersJsonWhereProductIsEligible() throws Exception {
        var mapper = new ObjectMapper();
        var empty = mapper.readTree("{\"products\":[]}");
        var present = mapper.readTree("{\"products\":[{\"code\":\"mp01690661\",\"eligibleForBcrs\":false}]}");
        var eligible = mapper.readTree("{\"products\":[{\"code\":\"mp01690661\",\"eligibleForBcrs\":true}]}");
        assertSame(eligible, BcrsPlpSearchJson.pickBest(java.util.List.of(empty, present, eligible), MP));
    }
}
