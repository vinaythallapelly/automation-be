package com.automationhub.saputilities.maintenance;

import com.automationhub.saputilities.hac.HacGroovyRunner;

import com.automationhub.commerce.CommerceProperties;
import com.automationhub.config.UatCredentialResolver;
import com.automationhub.config.UatProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HacBcrsCronServiceTest {

    @Test
    void previewInstallIsImpExImportCronJobNotScripting() {
        HacBcrsCronService service = service();
        HacBcrsCronRequest request = new HacBcrsCronRequest();
        request.setAction("INSTALL");
        request.setCronExpression("0 0/5 * * * ?");
        request.setImpex("""
                UPDATE Offer;id[unique=true];eligibleForBcrs;bcrsDepositAmount;totalBcrsContainers
                ;46987539;true;1.00;10
                """);
        String payload = service.preview(request).getScript();
        assertTrue(payload.contains("UPDATE Offer;id[unique=true];eligibleForBcrs;bcrsDepositAmount;totalBcrsContainers"));
        assertTrue(payload.contains(";46987539;true;1.00;10"));
        assertTrue(payload.contains("INSERT_UPDATE ImpExImportCronJob"));
        assertTrue(payload.contains("impexImportJob"));
        assertTrue(payload.contains("INSERT_UPDATE Trigger"));
        assertTrue(payload.contains("0 0/5 * * * ?"));
        assertFalse(payload.contains("ScriptingJob"));
        assertFalse(payload.contains("@Field String ACTION"));
        assertFalse(payload.contains("model://"));
    }

    @Test
    void defaultImpexIsTheSevenOfferRows() {
        String impex = service().defaultImpex();
        assertTrue(impex.startsWith("UPDATE Offer;id[unique=true];eligibleForBcrs;bcrsDepositAmount;totalBcrsContainers"));
        assertTrue(impex.contains(";46987539;true;1.00;10"));
        assertTrue(impex.contains(";46987745;true;0.60;6"));
        assertTrue(impex.contains(";46987420;true;1.20;12"));
        assertTrue(impex.contains(";47000047;true;2.00;20"));
        assertTrue(impex.contains(";47000365;true;0.20;2"));
        assertTrue(impex.contains(";46987694;true;0.60;6"));
        assertTrue(impex.contains(";46997754;true;0.20;2"));
        assertFalse(impex.contains("groovy"));
        assertFalse(impex.contains("ScriptingJob"));
    }

    @Test
    void runNowSendsOfferImpexOnly() {
        HacBcrsCronService service = service();
        HacBcrsCronRequest request = new HacBcrsCronRequest();
        request.setAction("RUN_NOW");
        request.setImpex("""
                UPDATE Offer;id[unique=true];eligibleForBcrs;bcrsDepositAmount;totalBcrsContainers
                ;46987539;true;1.00;10
                """);
        String payload = service.preview(request).getScript();
        assertTrue(payload.startsWith("UPDATE Offer"));
        assertFalse(payload.contains("ImpExImportCronJob"));
    }

    @Test
    void saveImpexRejectsEmptyBusinessRows() {
        HacBcrsCronService service = service();
        HacBcrsCronRequest request = new HacBcrsCronRequest();
        request.setAction("SAVE_IMPEX");
        request.setImpex("# just a comment");
        assertThrows(IllegalArgumentException.class, () -> service.preview(request));
    }

    private HacBcrsCronService service() {
        return new HacBcrsCronService(new HacGroovyRunner(
                new CommerceProperties(),
                new UatProperties(),
                new UatCredentialResolver(new UatProperties()),
                null,
                null
        ));
    }
}
