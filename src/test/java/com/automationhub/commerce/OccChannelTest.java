package com.automationhub.commerce;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OccChannelTest {

    @Test
    void wechatClientIdsIdentifyWechat() {
        assertEquals("wechat", OccChannel.fromClientId("wechat_mini"));
        assertEquals("wechat", OccChannel.fromClientId("L987O654tu321Tm233SD.mobileapp8XyB7Ab4mN"));
        assertEquals("wechat", OccChannel.normalize("WCMP"));
        assertTrue(OccChannel.wechatClientId("wcmp_client"));
    }

    @Test
    void trustedClientIsIsc() {
        assertEquals("isc", OccChannel.fromClientId("cag_trusted_client"));
        assertEquals("isc", OccChannel.normalize("isc"));
        assertEquals("isc", OccChannel.normalize(null));
        assertFalse(OccChannel.wechatClientId("cag_trusted_client"));
    }
}
