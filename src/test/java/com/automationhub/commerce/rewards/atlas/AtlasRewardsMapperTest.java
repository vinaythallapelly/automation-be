package com.automationhub.commerce.rewards.atlas;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AtlasRewardsMapperTest {

    private final AtlasRewardsMapper mapper = new AtlasRewardsMapper();
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void memberEnquiryMapsStorefrontCrFields() throws Exception {
        var body = json.readTree("""
                {"return_status":1,"return_message":"Success","data":{"card_lists":[{
                  "membership_type_code":"ChangiRewards",
                  "card_no":"00002001012133053539999",
                  "member_id":"81af80420e734c59946a6fd89db11f19",
                  "tier_code":"PLATINUM",
                  "total_points_bal":15540,
                  "holding_points":7260,
                  "redeemable_points":8200,
                  "current_tier_nett":13341,
                  "reward_cycle_lists":[{"points_type":"Current","cyc_end_date":"2025-04-30T00:00:00","points_expiring_date":"2025-04-30T00:00:00"}]
                }]}}
                """);
        assertTrue(mapper.atlasOk(body));
        assertEquals("0000200101213305353", mapper.changiRewardsCardNo(body));
        Map<String, Object> cr = mapper.crFromMemberEnquiry(body);
        assertEquals("PLATINUM", cr.get("currentTier"));
        assertEquals("0000200101213305353", cr.get("cardNumber"));
        assertEquals(15540.0, cr.get("rewardPoints"));
        assertEquals(8200.0, cr.get("redeemablePoints"));
        assertEquals(41.0, cr.get("balanceAmount"));
    }

    @Test
    void skyTraxGroupsByTypeAndExpiry() throws Exception {
        var body = json.readTree("""
                {"return_status":1,"return_message":"Success","data":{"active_voucher_lists":[
                  {"voucher_type_code":"EV5","voucher_type_name":"e-Voucher S$5","valid_from":"2025-01-01","valid_to":"2026-03-01","type_value":5},
                  {"voucher_type_code":"EV5","voucher_type_name":"e-Voucher S$5","valid_from":"2025-01-01","valid_to":"2026-03-01","type_value":5},
                  {"voucher_type_code":"EV10","voucher_type_name":"e-Voucher S$10","valid_from":"2025-01-01","valid_to":"2026-01-15","type_value":10}
                ]}}
                """);
        Map<String, Object> sky = mapper.skyTraxFromSummary(body);
        assertEquals(3, sky.get("totalVoucherCount"));
        assertEquals(20.0, sky.get("totalVoucherValue"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> vouchers = (List<Map<String, Object>>) sky.get("vouchers");
        assertEquals(2, vouchers.size());
        assertEquals("e-Voucher S$10", vouchers.get(0).get("name"));
        assertEquals(2, vouchers.get(1).get("count"));
    }

    @Test
    void requestBodiesMatchHybris() {
        assertEquals("Portal-ACC", AtlasRewardsService.memberEnquiry("abc").get("enquiry_code"));
        assertEquals("iSC", AtlasRewardsService.skyTraxRequest("abc", "").get("outlet_code"));
        assertEquals("cagfunded", AtlasRewardsService.skyTraxRequest("abc", "").get("filter_by_sub_category"));
        assertEquals("ISC", AtlasRewardsService.cardEnquiry("0001").get("cashier_id"));
        assertFalse(AtlasRewardsService.memberEnquiry("abc").containsKey("card_no"));
    }

    @Test
    void wrappedCardListsStillYieldsCardNumber() throws Exception {
        var body = json.readTree("""
                {"return_status":"1","return_message":"Success","data":{"card_lists":{
                  "card":[{"membership_type_code":"ChangiRewards","card_no":"0000200101213305353"}]
                }}}
                """);
        assertTrue(mapper.atlasOk(body));
        assertEquals("0000200101213305353", mapper.changiRewardsCardNo(body));
    }
}
