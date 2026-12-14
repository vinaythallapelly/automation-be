package com.automationhub.commerce.bcrs;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BcrsCartOptionsTest {

    @Test
    void defaultsToCartUpdatesAndPlaceOrder() {
        BcrsCartOptions options = BcrsCartOptions.parse(null, null, null, null, null, null);
        assertTrue(options.includeAdd());
        assertTrue(options.includeIncrease());
        assertTrue(options.includeDecrease());
        assertTrue(options.includePlace());
        assertFalse(options.includeRemove());
        assertEquals("home", options.collection());
        assertEquals("traveller:delivery", options.collectionDataTestId());
        assertEquals(1, options.addQty());
        assertEquals(3, options.increaseQty());
        assertEquals(1, options.decreaseQty());
    }

    @Test
    void parsesFlightCollectionAndSkipsRemoveWhenPlacing() {
        BcrsCartOptions options = BcrsCartOptions.parse("add,increase,remove", 1, 4, 2, "arrival", true);
        assertTrue(options.includePlace());
        assertFalse(options.includeRemove());
        assertEquals("arrival", options.collection());
        assertEquals("traveller:arrival", options.collectionDataTestId());
        assertTrue(options.needsFlight());
        assertFalse(options.needsHomeDelivery());
    }

    @Test
    void decreaseOnlyAddsEnoughQtyFirst() {
        BcrsCartOptions options = BcrsCartOptions.parse("decrease", 1, 3, 1, "departure", false);
        assertFalse(options.includeAdd());
        assertTrue(options.includeDecrease());
        assertFalse(options.includePlace());
        assertEquals(2, options.addQty());
        assertEquals("departure", options.collection());
    }
}
