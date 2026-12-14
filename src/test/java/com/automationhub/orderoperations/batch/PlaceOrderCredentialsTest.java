package com.automationhub.orderoperations.batch;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlaceOrderCredentialsTest {

    @Test
    void hydratesPasswordFromHubStoreWhenOrderOnlyHasEmail() {
        PlaceOrderUserStore store = storeWith("v9vi99@gmail.com", "04Feb1998", "");
        PlaceOrderModels.OrderSpec order = new PlaceOrderModels.OrderSpec();
        order.setEmail("v9vi99@gmail.com");
        order.setPassword("");
        order.setAccessToken("");
        PlaceOrderModels.BatchRequest request = new PlaceOrderModels.BatchRequest();
        request.setOrders(List.of(order));

        PlaceOrderModels.OrderSpec creds = PlaceOrderCredentials.resolve(order, request, store);

        assertNotNull(creds);
        assertEquals("v9vi99@gmail.com", creds.getEmail());
        assertEquals("04Feb1998", creds.getPassword());
    }

    @Test
    void doesNotTreatStorePresenceAsEnoughWithoutHydration() {
        PlaceOrderUserStore store = storeWith("shopper@cag.test", "secret", "");
        PlaceOrderModels.OrderSpec order = new PlaceOrderModels.OrderSpec();
        order.setEmail("shopper@cag.test");
        PlaceOrderModels.OrderSpec creds = PlaceOrderCredentials.resolve(order, new PlaceOrderModels.BatchRequest(), store);
        assertTrue(org.springframework.util.StringUtils.hasText(creds.getPassword()));
    }

    @Test
    void returnsNullWhenEmailUnknown() {
        PlaceOrderModels.OrderSpec order = new PlaceOrderModels.OrderSpec();
        order.setEmail("missing@cag.test");
        assertNull(PlaceOrderCredentials.resolve(order, new PlaceOrderModels.BatchRequest(), storeWith("other@cag.test", "x", "")));
    }

    private PlaceOrderUserStore storeWith(String email, String password, String token) {
        PlaceOrderUserStore store = new PlaceOrderUserStore(new ObjectMapper()) {
            @Override
            public java.util.Optional<StoredUser> find(String wanted) {
                if (email.equalsIgnoreCase(wanted)) {
                    StoredUser user = new StoredUser();
                    user.setEmail(email);
                    user.setPassword(password);
                    user.setAccessToken(token);
                    return java.util.Optional.of(user);
                }
                return java.util.Optional.empty();
            }
        };
        return store;
    }
}
