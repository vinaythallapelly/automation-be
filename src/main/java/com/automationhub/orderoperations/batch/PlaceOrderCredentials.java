package com.automationhub.orderoperations.batch;

import org.springframework.util.StringUtils;

final class PlaceOrderCredentials {

    private PlaceOrderCredentials() {
    }

    static PlaceOrderModels.OrderSpec resolve(PlaceOrderModels.OrderSpec spec, PlaceOrderModels.BatchRequest request,
                                              PlaceOrderUserStore userStore) {
        String email = emailOf(spec, request);
        if (!StringUtils.hasText(email)) {
            return null;
        }
        if (hasSecret(spec) && email.equalsIgnoreCase(spec.getEmail())) {
            return spec;
        }
        if (request != null && request.getOrders() != null) {
            for (PlaceOrderModels.OrderSpec order : request.getOrders()) {
                if (order != null && email.equalsIgnoreCase(order.getEmail()) && hasSecret(order)) {
                    return order;
                }
            }
        }
        if (request != null && request.getCustomers() != null) {
            for (PlaceOrderModels.CustomerSpec customer : request.getCustomers()) {
                if (customer != null && email.equalsIgnoreCase(customer.getEmail()) && hasSecret(customer.getPassword(), customer.getAccessToken())) {
                    return copy(customer.getEmail(), customer.getPassword(), customer.getAccessToken());
                }
            }
        }
        if (userStore == null) {
            return null;
        }
        return userStore.find(email)
                .filter(stored -> hasSecret(stored.getPassword(), stored.getAccessToken()))
                .map(stored -> copy(stored.getEmail(), stored.getPassword(), stored.getAccessToken()))
                .orElse(null);
    }

    private static String emailOf(PlaceOrderModels.OrderSpec spec, PlaceOrderModels.BatchRequest request) {
        if (spec != null && StringUtils.hasText(spec.getEmail())) {
            return spec.getEmail().trim();
        }
        if (request != null && StringUtils.hasText(request.getEmail())) {
            return request.getEmail().trim();
        }
        return "";
    }

    private static boolean hasSecret(PlaceOrderModels.OrderSpec spec) {
        return spec != null && hasSecret(spec.getPassword(), spec.getAccessToken());
    }

    private static boolean hasSecret(String password, String accessToken) {
        return StringUtils.hasText(password) || StringUtils.hasText(accessToken);
    }

    private static PlaceOrderModels.OrderSpec copy(String email, String password, String accessToken) {
        PlaceOrderModels.OrderSpec copy = new PlaceOrderModels.OrderSpec();
        copy.setEmail(email == null ? "" : email.trim());
        copy.setPassword(password);
        copy.setAccessToken(accessToken);
        copy.setUserSource("account");
        return copy;
    }
}
