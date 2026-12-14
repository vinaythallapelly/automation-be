package com.automationhub.commerce.bcrs;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BcrsPdpInventoryTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void readsFlagAndAmountFromInventoryJson() throws Exception {
        var json = mapper.readTree("""
                {"selectedOffer":"offer_1","shop":[{
                  "eligibleForBcrs":true,
                  "enBcrsDepositAmount":"$1.30",
                  "enBcrsDepositValue":1.3
                }]}
                """);
        assertTrue(BcrsPdpInventory.eligibleForBcrs(json));
        assertEquals(1.3, BcrsPdpInventory.depositValue(json, "en"), 0.001);
        assertTrue(BcrsPdpInventory.depositLineMatches("+S$1.30 BCRS Deposit ?", 1.3));
        assertTrue(BcrsPdpInventory.helpPopupMentionsBcrs(
                "BCRS Deposit\nBCRS (Beverage Container Return Scheme) is Singapore’s national recycling programme "
                        + "for eligible beverage containers. A refundable 10¢ deposit is added and can be claimed back "
                        + "by returning empty containers with the Deposit Mark. Learn More"));
        assertFalse(BcrsPdpInventory.helpPopupMentionsBcrs("+S$0.20 BCRS Deposit ?"));
        assertFalse(BcrsPdpInventory.helpPopupMentionsBcrs(""));
        assertTrue(BcrsPdpInventory.uiMatchesSap("+S$0.20 BCRS Deposit",
                new BcrsSapOffer("mp01690661", true, 0.20, 1, "offer-1")));
        assertTrue(BcrsPdpInventory.uiMatchesSap("+S$0.20 BCRS Deposit",
                new BcrsSapOffer("mp01690661", true, 0.10, 2, "offer-1")));
        assertFalse(BcrsPdpInventory.uiMatchesSap("+S$0.20 BCRS Deposit",
                new BcrsSapOffer("mp01690661", true, 0.10, 1, "offer-1")));
        assertTrue(BcrsPdpInventory.uiMatchesSap("+S$0.60 BCRS Deposit",
                new BcrsSapOffer("mp01690661", true, 0.20, 1, "offer-1"), 3));
        assertTrue(BcrsPdpInventory.isInventoryUrl("https://uat2.ishopchangi.com/bin/cag/inventory.json?code=mp01761661"));
        assertFalse(BcrsPdpInventory.isInventoryUrl("https://x/rest/v2/inventory.json"));
    }

    @Test
    void prefersZhAmountAndFallsBackToEn() throws Exception {
        var zh = mapper.readTree("{\"zhBcrsDepositAmount\":\"$0.60\",\"eligibleForBcrs\":true}");
        assertEquals(0.6, BcrsPdpInventory.depositValue(zh, "zh"), 0.001);
        var enOnly = mapper.readTree("{\"enBcrsDepositValue\":1.3,\"eligibleForBcrs\":true}");
        assertEquals(1.3, BcrsPdpInventory.depositValue(enOnly, "zh"), 0.001);
    }
}
