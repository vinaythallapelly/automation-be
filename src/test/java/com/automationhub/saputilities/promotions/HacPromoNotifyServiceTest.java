package com.automationhub.saputilities.promotions;

import com.automationhub.saputilities.files.HacDocumentService;
import com.automationhub.saputilities.files.HacFileOutputParser;
import com.automationhub.saputilities.hac.HacGroovyRunner;

import com.automationhub.commerce.CommerceProperties;
import com.automationhub.config.UatCredentialResolver;
import com.automationhub.config.UatProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HacPromoNotifyServiceTest {

    @Test
    void previewMapsTesterEmailAndOptionalOrder() {
        HacPromoNotifyService service = service();
        HacPromoNotifyRequest request = new HacPromoNotifyRequest();
        request.setEnv("local");
        request.setDryRun(true);
        request.setTesterEmail("qa@example.com");
        request.setEmails(List.of("ISC_TRAVELLER_ORDER_CONFIRMATION"));
        request.setDocuments(List.of("ACK_SLIP"));
        request.setLangs(List.of("en"));
        String script = service.preview(request).getScript();
        assertTrue(script.contains("@Field boolean DRY_RUN = true"));
        assertTrue(script.contains("@Field String OVERRIDE_EMAIL = \"qa@example.com\""));
        assertTrue(script.contains("@Field String ORDER_CODE = \"\""));
        assertTrue(script.contains("\"ISC_TRAVELLER_ORDER_CONFIRMATION\""));
        assertTrue(script.contains("\"ACK_SLIP\""));
        assertFalse(script.contains("__OVERRIDE_EMAIL__"));
        assertFalse(script.contains("__EMAILS__"));
    }

    @Test
    void sendRequiresTesterEmail() {
        HacPromoNotifyService service = service();
        HacPromoNotifyRequest request = new HacPromoNotifyRequest();
        request.setDryRun(false);
        request.setEmails(List.of("ISC_PROMOTION_COUPON_EMAIL"));
        assertThrows(IllegalArgumentException.class, () -> service.run(request));
    }

    @Test
    void needsAtLeastOneType() {
        HacPromoNotifyService service = service();
        assertThrows(IllegalArgumentException.class, () -> service.preview(new HacPromoNotifyRequest()));
    }

    private HacPromoNotifyService service() {
        HacGroovyRunner runner = new HacGroovyRunner(
                new CommerceProperties(),
                new UatProperties(),
                new UatCredentialResolver(new UatProperties()),
                null,
                null
        );
        return new HacPromoNotifyService(runner, new HacFileOutputParser(), new HacDocumentService(runner, new HacFileOutputParser()));
    }
}
