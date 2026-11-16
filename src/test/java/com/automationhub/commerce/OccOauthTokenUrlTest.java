package com.automationhub.commerce;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OccOauthTokenUrlTest {

    @Test
    void wechatUatCurlQueryEncodesDollarAndAt() {
        String url = CagCommerceClient.oauthQueryTokenUrl(
                "https://api-sap-uat.ishopchangi.com/authorizationserver/oauth/token",
                "L987O654tu321Tm233SD.mobileapp8XyB7Ab4mN",
                "uggyiUG41yg41yg34g1Ygy$bhj35@uhTRBE");
        assertEquals(
                "https://api-sap-uat.ishopchangi.com/authorizationserver/oauth/token"
                        + "?client_id=L987O654tu321Tm233SD.mobileapp8XyB7Ab4mN"
                        + "&client_secret=uggyiUG41yg41yg34g1Ygy%24bhj35%40uhTRBE"
                        + "&grant_type=client_credentials",
                url);
        assertFalse(url.contains("$$"));
        assertTrue(url.contains("%24"));
        assertTrue(url.contains("%40"));
    }

    @Test
    void sapCloudHtml403IsNotRetriedAsInvalidClient() {
        CommerceException forbidden = new CommerceException(
                "403 <!doctype html><html><body><h1 class=\"headline\">"
                        + "403: The server did not authorize the request.</h1>"
                        + "<span style=\"font-weight: 400\">SAP Commerce Cloud</span></body></html>");
        assertFalse(CagCommerceClient.tokenRejected(forbidden));
        assertTrue(CagCommerceClient.summarizeOccError(forbidden.getMessage()).contains("CCv2"));
    }

    @Test
    void localTomcatHtml404IsNotACloudBlock() {
        String message = CagCommerceClient.summarizeOccError(
                "404 <!DOCTYPE html> <html lang=\"en\"> <head> <title>404 Not Found</title> </head></html>");
        assertTrue(message.startsWith("404 OCC path not found"));
        assertFalse(message.contains("<!DOCTYPE"));
        assertFalse(CagCommerceClient.tokenRejected(new CommerceException(message)));
        assertTrue(CagCommerceClient.html404(new CommerceException(message)));
    }

    @Test
    void occPageParamsClampLikeSearch() {
        assertEquals(20, CagCommerceClient.occPageSize(null));
        assertEquals(10, CagCommerceClient.occPageSize(10));
        assertEquals(500, CagCommerceClient.occPageSize(500));
        assertEquals(1000, CagCommerceClient.occPageSize(5000));
        assertEquals(0, CagCommerceClient.occPage(null));
        assertEquals(2, CagCommerceClient.occPage(2));
        assertEquals(0, CagCommerceClient.occPage(-1));
    }

    @Test
    void cartFullMissingVoucherDealCodesFallsBackToDefault() {
        CommerceException missing = new CommerceException(
                "400 { \"errors\" : [ { \"message\" : \"no attribute Cart.voucherDealCodes found\", \"type\" : \"JaloSystemError\" } ] }");
        assertTrue(CagCommerceClient.missingTypeAttribute(missing));
        assertEquals("DEFAULT", CagCommerceClient.cartFieldsFallback("FULL", missing));
        assertEquals("BASIC", CagCommerceClient.cartFieldsFallback("DEFAULT", missing));
        assertNull(CagCommerceClient.cartFieldsFallback("BASIC", missing));
    }

    @Test
    void oauth401JsonIsRetried() {
        assertTrue(CagCommerceClient.tokenRejected(new CommerceException(
                "401 {\"error\":\"invalid_client\"}")));
        assertEquals(401, CagCommerceClient.leadingStatus("401 {\"error\":\"invalid_client\"}"));
    }

    @Test
    void localWechatCurlQuery() {
        String url = CagCommerceClient.oauthQueryTokenUrl(
                "https://localhost:9002/authorizationserver/oauth/token?unused=1",
                "wechat_mini",
                "vinay12345");
        assertEquals(
                "https://localhost:9002/authorizationserver/oauth/token"
                        + "?client_id=wechat_mini"
                        + "&client_secret=vinay12345"
                        + "&grant_type=client_credentials",
                url);
    }
}
