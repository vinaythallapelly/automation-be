package com.automationhub.playwright.browser;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ContextFactoryTest {

    @Test
    void originStripsPath() {
        assertEquals(
                "https://uat2.ishopchangi.com",
                ContextFactory.originOf("https://uat2.ishopchangi.com/en/home?cmode=tr"));
    }
}
