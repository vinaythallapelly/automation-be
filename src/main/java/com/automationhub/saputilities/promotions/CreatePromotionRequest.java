package com.automationhub.saputilities.promotions;

import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Data
public class CreatePromotionRequest {
    private String env;
    private String hacUrl;
    private String hacUsername;
    private String hacPassword;
    private boolean headless = true;

    /** META | LIST_COUPONS | CREATE_COUPON | CREATE_PROMO */
    private String mode = "META";

    private boolean publish;
    private String code;
    private String name;
    private String description;
    private String startDate;
    private String endDate;
    private Integer priority = 1000;
    private Integer maxAllowedRuns = 1;
    private Boolean stackable = true;
    private Boolean specialPromo = false;
    private Boolean bannerApproved = false;
    private String promotionLink;
    private String linkName;
    private String createdBy;
    private String website = "cagPromoGroup";

    /**
     * COUPON_AND_PROMO | COUPON_ONLY | PROMO_CODELESS | PROMO_WITH_CODE.
     * Blank = legacy withCoupon/couponMode fields below.
     */
    private String promoType;

    private boolean withCoupon;
    /** existing | new */
    private String couponMode = "existing";
    private String existingCouponId;
    private Map<String, Object> newCoupon = new LinkedHashMap<>();
    /** For CREATE_COUPON mode */
    private Map<String, Object> coupon = new LinkedHashMap<>();

    /** Existing PromotionSourceRuleTemplate.code (label-driven create). */
    private String templateCode;
    /** Currency for money maps — default SGD. */
    private String currency = "SGD";
    /**
     * Template fill params, e.g. offers, giftOffer, products, categories, shop,
     * minSpend/price/discount/percent/maxDiscount/quantity.
     */
    private Map<String, Object> params = new LinkedHashMap<>();

    private List<String> conditionIds = new ArrayList<>();
    private List<String> actionIds = new ArrayList<>();
    private Number actionPercent = 10;

    /**
     * Rule builder (Backoffice-style). Each node: {definitionId, params: {paramId: "raw string"}, children: [...]}.
     * Used when templateCode is blank and builderActions is non-empty.
     */
    private List<Map<String, Object>> builderConditions = new ArrayList<>();
    private List<Map<String, Object>> builderActions = new ArrayList<>();
}
