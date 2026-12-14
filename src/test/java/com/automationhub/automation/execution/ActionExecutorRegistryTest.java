package com.automationhub.automation.execution;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActionExecutorRegistryTest {

    @Test
    void registersExecutorsByActionCode() {
        ActionExecutor named = new ActionExecutor() {
            @Override
            public Set<String> actionCodes() {
                return Set.of(ActionCodes.OPEN_STOREFRONT, ActionCodes.OCC_ADD_TO_CART);
            }

            @Override
            public void execute(ActionExecutionContext context) {
            }
        };
        ActionExecutorRegistry registry = new ActionExecutorRegistry(List.of(named));
        assertEquals(2, registry.size());
        assertTrue(registry.supports(ActionCodes.OPEN_STOREFRONT));
        assertTrue(registry.supports(ActionCodes.OCC_ADD_TO_CART));
    }
}
