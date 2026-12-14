package com.automationhub.automation.suite.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BcrsSeedFileTest {

    @Test
    void suitesJsonContainsB1AndA2() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream in = new ClassPathResource("automation/suites/bcrs/bcrs-suites.json").getInputStream()) {
            BcrsCatalogSeeder.SeedFile seed = mapper.readValue(in, BcrsCatalogSeeder.SeedFile.class);
            assertFalse(seed.getActions().isEmpty());
            assertTrue(seed.getSuites().stream().anyMatch(suite -> "B1-AC-01".equals(suite.getCode())));
            assertTrue(seed.getSuites().stream().anyMatch(suite -> "A2-AC-01".equals(suite.getCode())));
            assertTrue(seed.getSuites().stream().anyMatch(suite -> "BCRS-A1-G1-WEB".equals(suite.getCode())));
            assertTrue(seed.getActions().stream().anyMatch(action -> "RESOLVE_BCRS_PLP_PRODUCTS".equals(action.getCode())));
            assertTrue(seed.getSuites().get(0) != null && "B1-AC-05".equals(seed.getSuites().get(0).getCode()));
            assertTrue(seed.getSuites().size() > 2 && "C1-CART-01".equals(seed.getSuites().get(2).getCode()));
            assertTrue(seed.getSuites().stream().anyMatch(suite -> "B1-AC-05".equals(suite.getCode())
                    && suite.getSteps().stream().anyMatch(step -> "RESOLVE_BCRS_PLP_PRODUCTS".equals(step.getAction()))));
            assertTrue(seed.getActions().stream().noneMatch(action -> action.getCode() != null && action.getCode().startsWith("OCC_")));
            assertTrue(seed.getSuites().stream()
                    .flatMap(suite -> suite.getSteps() == null ? java.util.stream.Stream.empty() : suite.getSteps().stream())
                    .noneMatch(step -> step.getAction() != null && step.getAction().startsWith("OCC_")));
        }
    }
}
