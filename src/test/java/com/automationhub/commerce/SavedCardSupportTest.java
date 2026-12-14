package com.automationhub.commerce;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SavedCardSupportTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void storeCardFlagAcceptsOnlyYes() {
        assertEquals("Y", SavedCardSupport.storeCardFlag("y"));
        assertEquals("Y", SavedCardSupport.storeCardFlag("Y"));
        assertEquals("N", SavedCardSupport.storeCardFlag("N"));
        assertEquals("N", SavedCardSupport.storeCardFlag(null));
    }

    @Test
    void mapsSavedCardsAndDropsCardsWithoutToken() throws Exception {
        var page = mapper.readTree("""
                {
                  "savedCards": [
                    {
                      "id": "8801",
                      "cardNumber": "************1111",
                      "cardType": { "code": "visa", "name": "Visa" },
                      "expiryMonth": "12",
                      "expiryYear": "2030",
                      "defaultPayment": true,
                      "saved": true,
                      "storeCardUniqueID": "token-1"
                    },
                    {
                      "id": "8802",
                      "cardNumber": "************4444",
                      "saved": true
                    }
                  ]
                }
                """);

        List<Map<String, Object>> cards = SavedCardSupport.fromPaymentPage(page);
        assertEquals(1, cards.size());
        assertEquals("8801", cards.get(0).get("id"));
        assertEquals("visa", cards.get(0).get("cardType"));
        assertEquals("************1111", cards.get(0).get("cardNumber"));
        assertEquals("token-1", SavedCardSupport.reusableToken(cards, "4111111111111111"));
        assertEquals("", SavedCardSupport.reusableToken(cards, "5555555555554444"));
    }

    @Test
    void mapsPaymentDetailsList() throws Exception {
        var details = mapper.readTree("""
                {
                  "paymentInfos": [
                    {
                      "id": "12",
                      "cardNumber": "*********4444",
                      "cardType": "master",
                      "expiryMonth": "03",
                      "expiryYear": "29",
                      "defaultPaymentInfo": true,
                      "storeCardUniqueID": "token-2"
                    }
                  ]
                }
                """);

        List<Map<String, Object>> cards = SavedCardSupport.fromPaymentDetails(details);
        assertEquals(1, cards.size());
        assertEquals("master", cards.get(0).get("cardType"));
        assertTrue(Boolean.TRUE.equals(cards.get(0).get("defaultPayment")));
        assertEquals("token-2", SavedCardSupport.reusableToken(cards, "5555555555554444"));
    }
}
