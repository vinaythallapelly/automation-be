package com.automationhub.promotionapproval;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class PromotionApprovalReq1Request {
    private String env = "local";
    private String backofficeUrl;
    private String makerUsername;
    private String makerPassword;
    private String ownerUsername;
    private String ownerPassword;
    /** HAC admin session used to seed PromotionSourceRule (local default admin/nimda). */
    private String hacUsername;
    private String hacPassword;
    /** Existing coupon promo to open instead of seeding. */
    private String couponPromoCode;
    /** Existing coupon-less promo to open instead of seeding. */
    private String noCouponPromoCode;
    private boolean seedViaHac = true;
    private boolean createPromos;
    private boolean submitForT4 = true;
    private boolean headless;
    private boolean captureVideo = true;
    private List<String> tests = new ArrayList<>(List.of("T1", "T2", "T4"));
    /** Skip cases before this id (e.g. T4 or R2-05) and reuse couponPromoCode. */
    private String resumeFrom;
}
