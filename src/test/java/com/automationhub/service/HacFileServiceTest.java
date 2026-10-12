package com.automationhub.service;

import com.automationhub.config.CommerceProperties;
import com.automationhub.config.UatCredentialResolver;
import com.automationhub.config.UatProperties;
import com.automationhub.dto.HacFileRequest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HacFileServiceTest {

    @Test
    void previewMapsOrderIntoLmsAndCdi() {
        HacFileService service = service();
        HacFileRequest request = new HacFileRequest();
        request.setEnv("local");
        request.setOrderCode("C2609222004");
        request.setIncludeXml(true);
        request.setIncludeTxt(true);
        request.setIncludeCdi(true);
        String script = service.preview(request).getScript();
        assertTrue(script.contains("@Field String ORDER_CODE = \"C2609222004\""));
        assertTrue(script.contains("@Field boolean INCLUDE_XML = true"));
        assertTrue(script.contains("@Field boolean INCLUDE_MASTER_SALES = true"));
        assertTrue(script.contains("@Field boolean INCLUDE_MERCHANT_SALES = true"));
        assertTrue(script.contains("========== NEXT SCRIPT =========="));
        assertTrue(script.contains("master_sales_report"));
        assertTrue(script.contains("merchant_master_sales_report"));
        assertFalse(script.contains("__ORDER_CODE__"));
        assertFalse(script.contains("__INCLUDE_XML__"));
        assertFalse(script.contains("__INCLUDE_MASTER_SALES__"));
        assertFalse(script.contains("__GENERATE_WAIT_SECONDS__"));
    }

    @Test
    void previewMasterSalesOnly() {
        HacFileService service = service();
        HacFileRequest request = new HacFileRequest();
        request.setOrderCode("C2609222004");
        request.setIncludeXml(false);
        request.setIncludeTxt(false);
        request.setIncludeCdi(false);
        request.setIncludeMasterSales(true);
        request.setIncludeMerchantSales(true);
        String script = service.preview(request).getScript();
        assertTrue(script.contains("@Field boolean INCLUDE_MASTER_SALES = true"));
        assertTrue(script.contains("MasterSalesReport.csv"));
        assertFalse(script.contains("========== NEXT SCRIPT =========="));
        assertFalse(script.contains("__INCLUDE_MERCHANT_SALES__"));
    }

    @Test
    void generateRequiresCommit() {
        HacFileService service = service();
        HacFileRequest request = new HacFileRequest();
        request.setOrderCode("C2609222004");
        request.setGenerateIfMissing(true);
        request.setCommit(false);
        assertThrows(IllegalArgumentException.class, () -> service.run(request));
    }

    @Test
    void orderCodeRequired() {
        HacFileService service = service();
        assertThrows(IllegalArgumentException.class, () -> service.preview(new HacFileRequest()));
    }

    private HacFileService service() {
        return new HacFileService(new HacGroovyRunner(
                new CommerceProperties(),
                new UatProperties(),
                new UatCredentialResolver(new UatProperties()),
                null,
                null
        ), new HacFileOutputParser());
    }
}
