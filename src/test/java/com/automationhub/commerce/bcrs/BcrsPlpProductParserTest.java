package com.automationhub.commerce.bcrs;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BcrsPlpProductParserTest {

    @Test
    void clampsCountToOneThroughTwentyFive() {
        assertEquals(1, BcrsPlpProductParser.clampCount(null));
        assertEquals(1, BcrsPlpProductParser.clampCount(0));
        assertEquals(25, BcrsPlpProductParser.clampCount(99));
        assertEquals(5, BcrsPlpProductParser.clampCount(5));
    }

    @Test
    void parsesPrefixedMpCodes() {
        assertEquals(
                java.util.List.of("MP12345", "MP67890"),
                BcrsPlpProductParser.parseMpCodes("BCRS_MP:MP12345,MP67890", 10));
        assertEquals(
                java.util.List.of("mp01690661"),
                BcrsPlpProductParser.parseMpCodes(
                        "BCRS_MP:mp01690661\nBCRS_SAP:mp01690661|true|0.2|2|offer-1", 5));
    }

    @Test
    void parsesSapOfferRowsFromGroovy() {
        var offers = BcrsPlpProductParser.parseSapOffers(
                "BCRS_MP:mp01690661,mp01761661\nBCRS_SAP:mp01690661|true|0.2|2|off1;mp01761661|true|0.10|1|off2",
                10);
        assertEquals(2, offers.size());
        assertEquals("mp01690661", offers.get(0).getProductCode());
        assertTrue(offers.get(0).isEligibleForBcrs());
        assertEquals(0.2, offers.get(0).getBcrsDepositAmount(), 0.001);
        assertEquals(2, offers.get(0).getTotalBcrsContainers());
        assertEquals("off1", offers.get(0).getOfferId());
        assertEquals("mp01761661", offers.get(1).getProductCode());
    }

    @Test
    void readsEligibleFlagFromSearchJson() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var json = mapper.readTree("{\"products\":[{\"code\":\"MP12345\",\"eligibleForBcrs\":true}]}");
        assertTrue(BcrsPlpProductParser.productPresent(json, "MP12345"));
        assertTrue(BcrsPlpProductParser.eligibleFlagForProduct(json, "MP12345"));
    }

    @Test
    void extractsMpFromUrlOrPlainCode() {
        assertEquals(
                java.util.List.of("mp01761661"),
                BcrsPlpProductParser.parseUserMpInput(
                        "https://uat2.ishopchangi.com/zh/product/crimson-ridge-mp01761661", 5));
        assertEquals(
                java.util.List.of("mp01761661", "mp01690661"),
                BcrsPlpProductParser.parseUserMpInput("mp01761661, mp01690661", 5));
        assertEquals("zh", BcrsPlpProductParser.normalizeLocale("ZH-CN"));
        assertEquals("en", BcrsPlpProductParser.normalizeLocale(null));
    }
}
