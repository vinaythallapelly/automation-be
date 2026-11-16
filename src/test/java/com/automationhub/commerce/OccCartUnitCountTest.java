package com.automationhub.commerce;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OccCartUnitCountTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void usesMatchingCartIdCount() throws Exception {
        var body = mapper.readTree("""
                {
                  "carts": [
                    { "cartId": "00279000", "count": 5, "cart": { "totalUnitCount": 5 } },
                    { "cartId": "other", "count": 2, "cart": { "totalUnitCount": 2 } }
                  ]
                }
                """);
        assertEquals(5, OccCartUnitCount.of(body, "00279000"));
    }

    @Test
    void sumsWhenCartIdMissing() throws Exception {
        var body = mapper.readTree("""
                {
                  "carts": [
                    { "cartId": "a", "count": 3 },
                    { "cartId": "b", "count": 2 }
                  ]
                }
                """);
        assertEquals(5, OccCartUnitCount.of(body, "missing"));
    }

    @Test
    void findsTravellerBagNotShopTogether() throws Exception {
        var body = mapper.readTree("""
                {
                  "carts": [
                    { "cartId": "tr", "type": "TRAVELLER", "count": 5 },
                    { "cartId": "nt", "type": "NONTRAVELLER", "count": 2 },
                    { "cartId": "st", "type": "TRAVELLER_SHOPTOGETHER", "count": 1 }
                  ]
                }
                """);
        var bag = OccCartUnitCount.bagForMode(body, "TRAVELLER", false);
        assertEquals("tr", bag.cartId());
        assertEquals(5, bag.count());
        assertEquals("st", OccCartUnitCount.bagForMode(body, "TRAVELLER", true).cartId());
        assertEquals("st", OccCartUnitCount.firstShopTogether(body).cartId());
    }

    @Test
    void miniCartUsesTypeAndNestedTotalUnitCount() throws Exception {
        var body = mapper.readTree("""
                {
                  "carts": [
                    { "cartId": "832d8374-fab4-4113-866d-9bee8c7fb23b", "type": "TRAVELLER", "cart": { "totalUnitCount": 2 } },
                    { "cartId": "c3d1cb00-c5ac-4b19-9641-7e6d3c4d6b12", "type": "NONTRAVELLER", "cart": { "totalUnitCount": 2 } }
                  ]
                }
                """);
        assertEquals("c3d1cb00-c5ac-4b19-9641-7e6d3c4d6b12",
                OccCartUnitCount.bagForMode(body, "NONTRAVELLER", false).cartId());
        assertEquals(2, OccCartUnitCount.of(body, "832d8374-fab4-4113-866d-9bee8c7fb23b"));
    }
}
