package com.automationhub.promotionapproval;

import com.automationhub.commerce.CommerceProperties;
import com.automationhub.config.UatCredentialResolver;
import com.automationhub.config.UatProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PromotionApprovalReq1ServiceTest {

    @Test
    void localEnvUsesLocalhostBackoffice() {
        CommerceProperties commerce = new CommerceProperties();
        CommerceProperties.Target local = new CommerceProperties.Target();
        local.setHostBase("https://localhost:9002");
        local.setBackofficeUrl("https://localhost:9002/backoffice");
        commerce.getTargets().put("local", local);
        PromotionApprovalReq1Service service = new PromotionApprovalReq1Service(
                commerce,
                new UatProperties(),
                new UatCredentialResolver(new UatProperties()),
                null,
                null,
                null,
                null,
                null);
        assertEquals("https://localhost:9002/backoffice", service.resolveBackofficeUrl("local", null));
        assertEquals("https://localhost:9002/backoffice",
                service.resolveBackofficeUrl("local", "https://dev.ishopchangi.com/backoffice"));
        assertEquals("https://127.0.0.1:9002/backoffice",
                service.resolveBackofficeUrl("local", "https://127.0.0.1:9002/backoffice/"));
    }
}
