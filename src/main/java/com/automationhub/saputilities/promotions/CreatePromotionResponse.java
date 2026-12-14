package com.automationhub.saputilities.promotions;

import lombok.Builder;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@Builder
public class CreatePromotionResponse {
    private boolean ok;
    private String env;
    private String hacUrl;
    private String mode;
    private String output;
    private String error;
    private String code;
    private String pk;
    private String couponId;
    private String result;
    private String template;
    @Builder.Default
    private List<Map<String, Object>> templates = new ArrayList<>();
    @Builder.Default
    private List<Map<String, Object>> conditions = new ArrayList<>();
    @Builder.Default
    private List<Map<String, Object>> actions = new ArrayList<>();
    @Builder.Default
    private List<Map<String, Object>> coupons = new ArrayList<>();
}
