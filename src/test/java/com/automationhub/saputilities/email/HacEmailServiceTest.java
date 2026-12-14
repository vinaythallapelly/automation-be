package com.automationhub.saputilities.email;

import com.automationhub.saputilities.hac.HacGroovyRunner;

import com.automationhub.commerce.CommerceProperties;
import com.automationhub.config.UatCredentialResolver;
import com.automationhub.config.UatProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HacEmailServiceTest {

    @Test
    void previewMapsOrderAndDryRunIntoGroovy() {
        HacEmailService service = service();
        HacEmailRequest request = new HacEmailRequest();
        request.setEnv("local");
        request.setDryRun(true);
        request.setCommit(false);
        request.setEmails(List.of("LANDSIDE_REMINDER"));
        request.setOrderCode("C2609232003");
        request.setConsignmentCode("LC2609232003");
        request.setLangs(List.of("en"));
        String script = service.preview(request).getScript();
        assertTrue(script.contains("@Field boolean DRY_RUN = true"));
        assertTrue(script.contains("\"LANDSIDE_REMINDER\""));
        assertTrue(script.contains("@Field String ORDER_CODE = \"C2609232003\""));
        assertTrue(script.contains("@Field String CONSIGNMENT_CODE = \"LC2609232003\""));
        assertFalse(script.contains("__ORDER_CODE__"));
    }

    @Test
    void landsideNeedsOrderOrConsignment() {
        HacEmailService service = service();
        HacEmailRequest request = new HacEmailRequest();
        request.setEmails(List.of("LANDSIDE_REMINDER"));
        assertThrows(IllegalArgumentException.class, () -> service.preview(request));
    }

    @Test
    void sendModeMapsDryRunOff() {
        HacEmailService service = service();
        HacEmailRequest request = new HacEmailRequest();
        request.setDryRun(false);
        request.setCommit(true);
        request.setEmails(List.of("ORDER_CONFIRMATION"));
        request.setOrderCode("C2609232003");
        request.setLangs(List.of("en"));
        String script = service.preview(request).getScript();
        assertTrue(script.contains("@Field boolean DRY_RUN = false"));
        assertTrue(script.contains("@Field String ORDER_CODE = \"C2609232003\""));
    }

    private HacEmailService service() {
        return new HacEmailService(new HacGroovyRunner(
                new CommerceProperties(),
                new UatProperties(),
                new UatCredentialResolver(new UatProperties()),
                null,
                null
        ));
    }
}
