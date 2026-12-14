package com.automationhub.orderoperations.batch;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

final class PlaceOrderRecipe {

    private PlaceOrderRecipe() {
    }

    static PlaceOrderModels.BatchRequest sanitize(ObjectMapper objectMapper, PlaceOrderModels.BatchRequest source) {
        if (source == null) {
            return null;
        }
        PlaceOrderModels.BatchRequest copy = objectMapper.convertValue(source, PlaceOrderModels.BatchRequest.class);
        copy.setToken("");
        List<PlaceOrderModels.CustomerSpec> customers = new ArrayList<>();
        if (copy.getCustomers() != null) {
            for (PlaceOrderModels.CustomerSpec customer : copy.getCustomers()) {
                if (customer == null || !StringUtils.hasText(customer.getEmail())) {
                    continue;
                }
                PlaceOrderModels.CustomerSpec safe = new PlaceOrderModels.CustomerSpec();
                safe.setEmail(customer.getEmail().trim());
                safe.setPassword("");
                safe.setAccessToken("");
                customers.add(safe);
            }
        }
        copy.setCustomers(customers);
        if (copy.getOrders() != null) {
            for (PlaceOrderModels.OrderSpec order : copy.getOrders()) {
                if (order == null) {
                    continue;
                }
                order.setPassword("");
                order.setAccessToken("");
            }
        }
        return copy;
    }

    static boolean canRerun(PlaceOrderModels.BatchRequest recipe) {
        if (recipe == null || recipe.getOrders() == null || recipe.getOrders().isEmpty()) {
            return false;
        }
        return recipe.getOrders().stream().anyMatch(order ->
                order != null && order.getConsignments() != null && !order.getConsignments().isEmpty());
    }
}
