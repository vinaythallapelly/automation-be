package com.automationhub.playwright.browser;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrowserFactoryTest {

    @Test
    void detectsSigkillLaunchCrash() {
        RuntimeException error = new RuntimeException(
                "TargetClosedError: process did exit: exitCode=null, signal=SIGKILL");
        assertTrue(BrowserFactory.isLaunchCrash(error));
    }

    @Test
    void ignoresUnrelatedPlaywrightErrors() {
        assertFalse(BrowserFactory.isLaunchCrash(new RuntimeException("Timeout 30000ms exceeded")));
    }

    @Test
    void detectsTargetClosed() {
        assertTrue(BrowserFactory.isLaunchCrash(new RuntimeException("Target page, context or browser has been closed")));
    }

    @Test
    void detectsMissingChannelAndAbort() {
        assertTrue(BrowserFactory.isLaunchCrash(new RuntimeException(
                "Chromium distribution 'msedge' is not found at /Applications/Microsoft Edge.app")));
        assertTrue(BrowserFactory.isLaunchCrash(new RuntimeException("EXC_CRASH (SIGABRT) Abort trap: 6")));
    }
}
