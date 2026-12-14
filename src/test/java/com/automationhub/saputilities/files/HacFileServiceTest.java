package com.automationhub.saputilities.files;

import com.automationhub.saputilities.hac.HacGroovyRunner;

import com.automationhub.commerce.CommerceProperties;
import com.automationhub.config.UatCredentialResolver;
import com.automationhub.config.UatProperties;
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
        assertTrue(script.contains("@Field boolean INCLUDE_CDI = true"));
        assertTrue(script.contains("@Field boolean INCLUDE_REFUND_CDI = true"));
        assertTrue(script.contains("@Field boolean INCLUDE_SHOP_TOGETHER_REFUND = true"));
        assertTrue(script.contains("@Field boolean INCLUDE_MASTER_SALES = true"));
        assertTrue(script.contains("@Field boolean INCLUDE_MERCHANT_SALES = true"));
        assertTrue(script.contains("========== NEXT SCRIPT =========="));
        assertTrue(script.contains("master_sales_report"));
        assertTrue(script.contains("merchant_master_sales_report"));
        assertFalse(script.contains("__ORDER_CODE__"));
        assertFalse(script.contains("__INCLUDE_XML__"));
        assertFalse(script.contains("__INCLUDE_CDI__"));
        assertFalse(script.contains("__INCLUDE_MASTER_SALES__"));
        assertFalse(script.contains("__TXT_FROM_DATE__"));
        assertFalse(script.contains("__CDI_FROM_DATE__"));
        assertFalse(script.contains("__MASTER_FROM_DATE__"));
        assertFalse(script.contains("__GENERATE_WAIT_SECONDS__"));
    }

    @Test
    void previewMasterSalesOnly() {
        HacFileService service = service();
        HacFileRequest request = new HacFileRequest();
        request.setOrderCode("C2609222004");
        request.setIncludeXml(false);
        request.setIncludeTxt(false);
        request.setIncludeReturnXml(false);
        request.setIncludeReturnTxt(false);
        request.setIncludeCdi(false);
        request.setIncludeReturnCdi(false);
        request.setIncludeShopTogether(false);
        request.setIncludeShopTogetherRefund(false);
        request.setIncludeMasterSales(true);
        request.setIncludeMerchantSales(true);
        String script = service.preview(request).getScript();
        assertTrue(script.contains("@Field boolean INCLUDE_MASTER_SALES = true"));
        assertTrue(script.contains("MasterSalesReport.csv"));
        assertTrue(script.contains("@Field String MASTER_FROM_DATE"));
        assertFalse(script.contains("========== NEXT SCRIPT =========="));
        assertFalse(script.contains("__INCLUDE_MERCHANT_SALES__"));
        assertFalse(script.contains("__MASTER_FROM_DATE__"));
    }

    @Test
    void previewMapsTxtAndCdiDates() {
        HacFileService service = service();
        HacFileRequest request = new HacFileRequest();
        request.setOrderCode("C2609222004");
        request.setIncludeXml(false);
        request.setIncludeTxt(true);
        request.setIncludeCdi(true);
        request.setIncludeMasterSales(false);
        request.setIncludeMerchantSales(false);
        request.setTxtFromDate("2026-11-01");
        request.setTxtToDate("2026-11-09");
        request.setCdiFromDate("2026-11-01");
        request.setCdiToDate("2026-11-09");
        String script = service.preview(request).getScript();
        assertTrue(script.contains("@Field String TXT_FROM_DATE = \"2026-11-01\""));
        assertTrue(script.contains("@Field String TXT_TO_DATE = \"2026-11-09\""));
        assertTrue(script.contains("@Field String CDI_FROM_DATE = \"2026-11-01\""));
        assertTrue(script.contains("@Field String CDI_TO_DATE = \"2026-11-09\""));
        assertFalse(script.contains("__TXT_FROM_DATE__"));
        assertFalse(script.contains("__CDI_TO_DATE__"));
        assertTrue(script.contains("generateTxtForDateRange"));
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
    void orderCodeRequiredForXml() {
        HacFileService service = service();
        assertThrows(IllegalArgumentException.class, () -> service.preview(new HacFileRequest()));
    }

    @Test
    void dateRangeCdiDoesNotNeedOrderCode() {
        HacFileService service = service();
        HacFileRequest request = new HacFileRequest();
        request.setIncludeXml(false);
        request.setIncludeTxt(false);
        request.setIncludeReturnXml(false);
        request.setIncludeReturnTxt(false);
        request.setIncludeCdi(true);
        request.setIncludeReturnCdi(true);
        request.setIncludeShopTogether(true);
        request.setIncludeShopTogetherRefund(true);
        request.setIncludeMasterSales(false);
        request.setIncludeMerchantSales(false);
        request.setCdiFromDate("2026-11-04");
        request.setCdiToDate("2026-11-09");
        String script = service.preview(request).getScript();
        assertTrue(script.contains("@Field String CDI_FROM_DATE = \"2026-11-04\""));
        assertFalse(script.contains("__ORDER_CODE__"));
    }

    private HacFileService service() {
        return new HacFileService(new HacGroovyRunner(
                new CommerceProperties(),
                new UatProperties(),
                new UatCredentialResolver(new UatProperties()),
                null,
                null
        ), new HacFileOutputParser(), null);
    }
}
