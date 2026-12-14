package com.automationhub.promotionapproval;

import lombok.Builder;
import lombok.Getter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Builder
public class PromotionApprovalReq1Response {
    private boolean ok;
    private String env;
    private String backofficeUrl;
    private String runId;
    private String makerUsername;
    private String ownerUsername;
    private String couponPromoCode;
    private String noCouponPromoCode;
    private String error;
    @Builder.Default
    private List<CaseResult> cases = new ArrayList<>();
    @Builder.Default
    private List<String> screenshots = new ArrayList<>();
    @Builder.Default
    private List<String> videos = new ArrayList<>();

    @Getter
    @Builder
    public static class CaseResult {
        private String id;
        private boolean ok;
        private String summary;
        private String detail;
        private String screenshot;
    }
}
