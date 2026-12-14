package com.automationhub.config;

import com.automationhub.automation.run.TestRun;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UatCredentialResolverTest {

    @Test
    void runBodyOverridesConfig() {
        UatProperties properties = new UatProperties();
        properties.getStorefront().setHttpBasicUser("cfg-basic");
        properties.getStorefront().setHttpBasicPassword("cfg-basic-pw");
        properties.getHac().setUsername("cfg-hac");
        properties.getHac().setPassword("cfg-hac-pw");

        TestRun run = new TestRun();
        run.setHttpBasicUser("postman-basic");
        run.setHttpBasicPassword("postman-basic-pw");
        run.setHacUsername("postman-hac");
        run.setHacPassword("postman-hac-pw");

        UatCredentialResolver resolver = new UatCredentialResolver(properties);
        assertEquals("postman-basic", resolver.httpBasicUser(run));
        assertEquals("postman-basic-pw", resolver.httpBasicPassword(run));
        assertEquals("postman-hac", resolver.hacUser(run));
        assertEquals("postman-hac-pw", resolver.hacPassword(run));
    }

    @Test
    void emptyRunFieldsFallBackToConfig() {
        UatProperties properties = new UatProperties();
        properties.getStorefront().setHttpBasicUser("isc");
        properties.getStorefront().setHttpBasicPassword("gate");
        properties.getHac().setUsername("hac-user");
        properties.getHac().setPassword("hac-pass");

        TestRun run = new TestRun();
        run.setHttpBasicUser("");
        run.setHacUsername("  ");

        UatCredentialResolver resolver = new UatCredentialResolver(properties);
        assertEquals("isc", resolver.httpBasicUser(run));
        assertEquals("gate", resolver.httpBasicPassword(run));
        assertEquals("hac-user", resolver.hacUser(run));
        assertEquals("hac-pass", resolver.hacPassword(run));
    }

    @Test
    void makerOwnerUseEnvThenImpExUidPassword() {
        UatProperties properties = new UatProperties();
        properties.getBackoffice().setMakerUsername("emp.promomaker");
        properties.getBackoffice().setMakerPassword("");
        properties.getBackoffice().setOwnerUsername("emp.promoowner");
        properties.getBackoffice().setOwnerPassword("");
        UatCredentialResolver resolver = new UatCredentialResolver(properties);
        assertEquals("emp.promomaker", resolver.makerUser(null));
        assertEquals("emp.promomaker", resolver.makerPassword("emp.promomaker", null));
        assertEquals("run-maker", resolver.makerUser("run-maker"));
        assertEquals("secret", resolver.makerPassword("run-maker", "secret"));
        assertEquals("emp.promoowner", resolver.ownerPassword("emp.promoowner", ""));
    }

    @Test
    void defaultHttpBasicIsUat2BrowserLogin() {
        UatCredentialResolver resolver = new UatCredentialResolver(new UatProperties());
        assertEquals("isc", resolver.httpBasicUser(null));
        assertEquals("qD3Ftc", resolver.httpBasicPassword(null));
    }
}
