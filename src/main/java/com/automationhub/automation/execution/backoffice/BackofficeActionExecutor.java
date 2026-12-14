package com.automationhub.automation.execution.backoffice;

import com.automationhub.commerce.bcrs.BcrsTestDataService;
import com.automationhub.config.UatCredentialResolver;
import com.automationhub.promotionapproval.PromotionApprovalReq1Request;
import com.automationhub.promotionapproval.PromotionApprovalReq1Response;
import com.automationhub.automation.execution.ActionCodes;
import com.automationhub.automation.execution.ActionExecutionContext;
import com.automationhub.automation.execution.ActionExecutor;
import com.automationhub.automation.execution.StepRunner;
import com.automationhub.playwright.actions.backoffice.BackofficeActions;
import com.automationhub.promotionapproval.PromotionApprovalReq1Service;
import com.microsoft.playwright.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class BackofficeActionExecutor implements ActionExecutor {

    private static final String PAGE = "backoffice";

    private final StepRunner stepRunner;
    private final BackofficeActions backofficeActions;
    private final BcrsTestDataService testDataService;
    private final UatCredentialResolver credentials;
    private final PromotionApprovalReq1Service promotionApprovalReq1Service;
    private final com.automationhub.promotionapproval.PromotionApprovalReq2Service promotionApprovalReq2Service;
    private final com.automationhub.promotionapproval.PromotionApprovalReq4Service promotionApprovalReq4Service;
    private final com.automationhub.promotionapproval.PromotionApprovalReq56Service promotionApprovalReq56Service;
    private final com.automationhub.promotionapproval.PromotionApprovalReq7Service promotionApprovalReq7Service;
    private final com.automationhub.promotionapproval.PromotionApprovalReq910Service promotionApprovalReq910Service;
    private final com.automationhub.promotionapproval.PromotionApprovalReq1112Service promotionApprovalReq1112Service;
    private final com.automationhub.promotionapproval.PromotionApprovalReq13Service promotionApprovalReq13Service;
    private final com.automationhub.promotionapproval.PromotionApprovalReq14Service promotionApprovalReq14Service;
    private final com.automationhub.promotionapproval.PromotionApprovalReq1516Service promotionApprovalReq1516Service;
    private final com.automationhub.promotionapproval.PromotionApprovalReq17Service promotionApprovalReq17Service;
    private final com.automationhub.promotionapproval.PromotionApprovalReq1820Service promotionApprovalReq1820Service;

    @Override
    public Set<String> actionCodes() {
        return Set.of(
                ActionCodes.OPEN_BACKOFFICE,
                ActionCodes.BO_LOGIN,
                ActionCodes.BO_OPEN_OFFER,
                ActionCodes.BO_VERIFY_OFFER_BCRS,
                ActionCodes.BO_CREATE_RETURN,
                ActionCodes.BO_OPEN_SALES_REPORT,
                ActionCodes.BO_PROMO_APPROVAL_REQ1,
                ActionCodes.BO_PROMO_APPROVAL_REQ2,
                ActionCodes.BO_PROMO_APPROVAL_REQ4,
                ActionCodes.BO_PROMO_APPROVAL_REQ56,
                ActionCodes.BO_PROMO_APPROVAL_REQ7,
                ActionCodes.BO_PROMO_APPROVAL_REQ910,
                ActionCodes.BO_PROMO_APPROVAL_REQ1112,
                ActionCodes.BO_PROMO_APPROVAL_REQ13,
                ActionCodes.BO_PROMO_APPROVAL_REQ14,
                ActionCodes.BO_PROMO_APPROVAL_REQ1516,
                ActionCodes.BO_PROMO_APPROVAL_REQ17,
                ActionCodes.BO_PROMO_APPROVAL_REQ1820
        );
    }

    @Override
    public void execute(ActionExecutionContext context) {
        String code = context.getAction().getActionCode();
        if (ActionCodes.BO_PROMO_APPROVAL_REQ1.equals(code)) {
            stepRunner.runApi(context, () -> runReq1(context));
            return;
        }
        if (ActionCodes.BO_PROMO_APPROVAL_REQ2.equals(code)) {
            stepRunner.runApi(context, () -> runReq2(context));
            return;
        }
        if (ActionCodes.BO_PROMO_APPROVAL_REQ4.equals(code)) {
            stepRunner.runApi(context, () -> runReq4(context));
            return;
        }
        if (ActionCodes.BO_PROMO_APPROVAL_REQ56.equals(code)) {
            stepRunner.runApi(context, () -> runReq56(context));
            return;
        }
        if (ActionCodes.BO_PROMO_APPROVAL_REQ7.equals(code)) {
            stepRunner.runApi(context, () -> runReq7(context));
            return;
        }
        if (ActionCodes.BO_PROMO_APPROVAL_REQ910.equals(code)) {
            stepRunner.runApi(context, () -> runReq910(context));
            return;
        }
        if (ActionCodes.BO_PROMO_APPROVAL_REQ1112.equals(code)) {
            stepRunner.runApi(context, () -> runReq1112(context));
            return;
        }
        if (ActionCodes.BO_PROMO_APPROVAL_REQ13.equals(code)) {
            stepRunner.runApi(context, () -> runReq13(context));
            return;
        }
        if (ActionCodes.BO_PROMO_APPROVAL_REQ14.equals(code)) {
            stepRunner.runApi(context, () -> runReq14(context));
            return;
        }
        if (ActionCodes.BO_PROMO_APPROVAL_REQ1516.equals(code)) {
            stepRunner.runApi(context, () -> runReq1516(context));
            return;
        }
        if (ActionCodes.BO_PROMO_APPROVAL_REQ17.equals(code)) {
            stepRunner.runApi(context, () -> runReq17(context));
            return;
        }
        if (ActionCodes.BO_PROMO_APPROVAL_REQ1820.equals(code)) {
            stepRunner.runApi(context, () -> runReq1820(context));
            return;
        }
        stepRunner.runUi(context, PAGE, page -> dispatch(code, context, page));
    }

    private String dispatch(String code, ActionExecutionContext ctx, Page page) {
        return switch (code) {
            case ActionCodes.OPEN_BACKOFFICE -> {
                backofficeActions.open(page);
                yield "Opened Backoffice " + page.url();
            }
            case ActionCodes.BO_LOGIN -> {
                backofficeActions.login(page, credentials.backofficeUser(ctx.getRun()), credentials.backofficePassword(ctx.getRun()));
                yield "Backoffice login succeeded";
            }
            case ActionCodes.BO_OPEN_OFFER, ActionCodes.BO_VERIFY_OFFER_BCRS -> verifyOffer(ctx, page);
            case ActionCodes.BO_CREATE_RETURN -> createReturn(ctx, page);
            case ActionCodes.BO_OPEN_SALES_REPORT -> openSalesReport(page);
            default -> throw new IllegalArgumentException("Unsupported Backoffice action: " + code);
        };
    }

    private String verifyOffer(ActionExecutionContext ctx, Page page) {
        String sku = testDataService.resolveSkuCode(ctx);
        if (!StringUtils.hasText(sku)) {
            throw new RuntimeException("provision TREX-synced BCRS offer: no offer code for Backoffice inspect.");
        }
        String body = backofficeActions.searchOffer(page, sku);
        boolean expectEligible = ctx.boolParam("eligibleForBcrs", true);
        boolean mentions = body.contains("eligibleForBcrs") || body.toLowerCase().contains("bcrs");
        if (expectEligible && !mentions) {
            throw new RuntimeException("Offer " + sku + " editor does not show BCRS fields. Body excerpt: "
                    + body.substring(0, Math.min(body.length(), 500)));
        }
        return "Backoffice offer " + sku + " BCRS fields visible=" + mentions;
    }

    private String createReturn(ActionExecutionContext ctx, Page page) {
        String orderCode = ctx.param("orderCode");
        if (!StringUtils.hasText(orderCode) && ctx.runtimeValue("orderCode") != null) {
            orderCode = String.valueOf(ctx.runtimeValue("orderCode"));
        }
        if (!StringUtils.hasText(orderCode)) {
            throw new RuntimeException("orderCode is required for BO_CREATE_RETURN");
        }
        boolean refundBcrs = ctx.boolParam("refundBcrs", true);
        int qty = ctx.intParam("qty", 0);
        return backofficeActions.createReturn(page, orderCode, refundBcrs, qty);
    }

    private String runReq1(ActionExecutionContext ctx) {
        PromotionApprovalReq1Request request = new PromotionApprovalReq1Request();
        request.setEnv(ctx.param("env", "local"));
        request.setBackofficeUrl(ctx.param("backofficeUrl"));
        request.setMakerUsername(first(ctx.param("makerUsername"), credentials.makerUser(null)));
        request.setMakerPassword(first(ctx.param("makerPassword"), credentials.makerPassword(request.getMakerUsername(), null)));
        request.setOwnerUsername(first(ctx.param("ownerUsername"), credentials.ownerUser(null)));
        request.setOwnerPassword(first(ctx.param("ownerPassword"), credentials.ownerPassword(request.getOwnerUsername(), null)));
        request.setCouponPromoCode(ctx.param("couponPromoCode"));
        request.setNoCouponPromoCode(ctx.param("noCouponPromoCode"));
        request.setCreatePromos(ctx.boolParam("createPromos", true));
        request.setSubmitForT4(ctx.boolParam("submitForT4", true));
        request.setHeadless(ctx.boolParam("headless", false));
        request.setCaptureVideo(ctx.boolParam("captureVideo", true));
        String tests = ctx.param("tests");
        if (StringUtils.hasText(tests)) {
            request.setTests(List.of(tests.split("[,\\s]+")));
        }
        PromotionApprovalReq1Response result = promotionApprovalReq1Service.run(request);
        ctx.putRuntime("couponPromoCode", result.getCouponPromoCode());
        ctx.putRuntime("noCouponPromoCode", result.getNoCouponPromoCode());
        if (!result.isOk()) {
            throw new RuntimeException(result.getError() == null ? "ISCCR-23944 Req 1 failed" : result.getError());
        }
        return "ISCCR-23944 Req 1 passed. screenshots=" + result.getScreenshots()
                + " videos=" + result.getVideos();
    }

    private String runReq2(ActionExecutionContext ctx) {
        PromotionApprovalReq1Request request = new PromotionApprovalReq1Request();
        request.setEnv(ctx.param("env", "local"));
        request.setBackofficeUrl(ctx.param("backofficeUrl"));
        request.setMakerUsername(first(ctx.param("makerUsername"), credentials.makerUser(null)));
        request.setMakerPassword(first(ctx.param("makerPassword"), credentials.makerPassword(request.getMakerUsername(), null)));
        request.setOwnerUsername(first(ctx.param("ownerUsername"), credentials.ownerUser(null)));
        request.setOwnerPassword(first(ctx.param("ownerPassword"), credentials.ownerPassword(request.getOwnerUsername(), null)));
        request.setCouponPromoCode(ctx.param("couponPromoCode"));
        request.setNoCouponPromoCode(ctx.param("noCouponPromoCode"));
        request.setResumeFrom(ctx.param("resumeFrom"));
        request.setHeadless(ctx.boolParam("headless", false));
        request.setCaptureVideo(ctx.boolParam("captureVideo", true));
        String tests = ctx.param("tests");
        if (StringUtils.hasText(tests)) {
            request.setTests(List.of(tests.split("[,\\s]+")));
        } else {
            request.setTests(List.of());
        }
        PromotionApprovalReq1Response result = promotionApprovalReq2Service.run(request);
        ctx.putRuntime("couponPromoCode", result.getCouponPromoCode());
        ctx.putRuntime("noCouponPromoCode", result.getNoCouponPromoCode());
        if (!result.isOk()) {
            throw new RuntimeException(result.getError() == null ? "ISCCR-23944 Req 2 failed" : result.getError());
        }
        return "ISCCR-23944 Req 2 passed. screenshots=" + result.getScreenshots()
                + " videos=" + result.getVideos();
    }

    private String runReq4(ActionExecutionContext ctx) {
        PromotionApprovalReq1Request request = new PromotionApprovalReq1Request();
        request.setEnv(ctx.param("env", "local"));
        request.setBackofficeUrl(ctx.param("backofficeUrl"));
        request.setMakerUsername(first(ctx.param("makerUsername"), credentials.makerUser(null)));
        request.setMakerPassword(first(ctx.param("makerPassword"), credentials.makerPassword(request.getMakerUsername(), null)));
        request.setOwnerUsername(first(ctx.param("ownerUsername"), credentials.ownerUser(null)));
        request.setCouponPromoCode(ctx.param("couponPromoCode"));
        request.setNoCouponPromoCode(ctx.param("noCouponPromoCode"));
        request.setResumeFrom(ctx.param("resumeFrom"));
        request.setSeedViaHac(ctx.boolParam("seedViaHac", true));
        request.setHeadless(ctx.boolParam("headless", false));
        request.setCaptureVideo(ctx.boolParam("captureVideo", true));
        String tests = ctx.param("tests");
        if (StringUtils.hasText(tests)) {
            request.setTests(List.of(tests.split("[,\\s]+")));
        } else {
            request.setTests(List.of());
        }
        PromotionApprovalReq1Response result = promotionApprovalReq4Service.run(request);
        ctx.putRuntime("couponPromoCode", result.getCouponPromoCode());
        if (!result.isOk()) {
            throw new RuntimeException(result.getError() == null ? "ISCCR-23944 Req 4 failed" : result.getError());
        }
        return "ISCCR-23944 Req 4 passed. screenshots=" + result.getScreenshots()
                + " videos=" + result.getVideos();
    }

    private String runReq56(ActionExecutionContext ctx) {
        PromotionApprovalReq1Request request = new PromotionApprovalReq1Request();
        request.setEnv(ctx.param("env", "local"));
        request.setBackofficeUrl(ctx.param("backofficeUrl"));
        request.setMakerUsername(first(ctx.param("makerUsername"), credentials.makerUser(null)));
        request.setMakerPassword(first(ctx.param("makerPassword"), credentials.makerPassword(request.getMakerUsername(), null)));
        request.setOwnerUsername(first(ctx.param("ownerUsername"), credentials.ownerUser(null)));
        request.setCouponPromoCode(ctx.param("couponPromoCode"));
        request.setNoCouponPromoCode(ctx.param("noCouponPromoCode"));
        request.setResumeFrom(ctx.param("resumeFrom"));
        request.setSeedViaHac(ctx.boolParam("seedViaHac", true));
        request.setHeadless(ctx.boolParam("headless", false));
        request.setCaptureVideo(ctx.boolParam("captureVideo", true));
        String tests = ctx.param("tests");
        if (StringUtils.hasText(tests)) {
            request.setTests(List.of(tests.split("[,\\s]+")));
        } else {
            request.setTests(List.of());
        }
        PromotionApprovalReq1Response result = promotionApprovalReq56Service.run(request);
        ctx.putRuntime("couponPromoCode", result.getCouponPromoCode());
        if (!result.isOk()) {
            throw new RuntimeException(result.getError() == null ? "ISCCR-23944 Req 5/6 failed" : result.getError());
        }
        return "ISCCR-23944 Req 5/6 passed. screenshots=" + result.getScreenshots()
                + " videos=" + result.getVideos();
    }

    private String runReq7(ActionExecutionContext ctx) {
        PromotionApprovalReq1Request request = new PromotionApprovalReq1Request();
        request.setEnv(ctx.param("env", "local"));
        request.setBackofficeUrl(ctx.param("backofficeUrl"));
        request.setMakerUsername(first(ctx.param("makerUsername"), credentials.makerUser(null)));
        request.setMakerPassword(first(ctx.param("makerPassword"), credentials.makerPassword(request.getMakerUsername(), null)));
        request.setOwnerUsername(first(ctx.param("ownerUsername"), credentials.ownerUser(null)));
        request.setCouponPromoCode(ctx.param("couponPromoCode"));
        request.setNoCouponPromoCode(ctx.param("noCouponPromoCode"));
        request.setResumeFrom(ctx.param("resumeFrom"));
        request.setSeedViaHac(ctx.boolParam("seedViaHac", true));
        request.setHeadless(ctx.boolParam("headless", false));
        request.setCaptureVideo(ctx.boolParam("captureVideo", true));
        String tests = ctx.param("tests");
        if (StringUtils.hasText(tests)) {
            request.setTests(List.of(tests.split("[,\\s]+")));
        } else {
            request.setTests(List.of());
        }
        PromotionApprovalReq1Response result = promotionApprovalReq7Service.run(request);
        ctx.putRuntime("couponPromoCode", result.getCouponPromoCode());
        if (!result.isOk()) {
            throw new RuntimeException(result.getError() == null ? "ISCCR-23944 Req 7 failed" : result.getError());
        }
        return "ISCCR-23944 Req 7 passed. screenshots=" + result.getScreenshots()
                + " videos=" + result.getVideos();
    }

    private String runReq910(ActionExecutionContext ctx) {
        PromotionApprovalReq1Request request = new PromotionApprovalReq1Request();
        request.setEnv(ctx.param("env", "local"));
        request.setBackofficeUrl(ctx.param("backofficeUrl"));
        request.setMakerUsername(first(ctx.param("makerUsername"), credentials.makerUser(null)));
        request.setMakerPassword(first(ctx.param("makerPassword"), credentials.makerPassword(request.getMakerUsername(), null)));
        request.setOwnerUsername(first(ctx.param("ownerUsername"), credentials.ownerUser(null)));
        request.setOwnerPassword(first(ctx.param("ownerPassword"), credentials.ownerPassword(request.getOwnerUsername(), null)));
        request.setCouponPromoCode(ctx.param("couponPromoCode"));
        request.setNoCouponPromoCode(ctx.param("noCouponPromoCode"));
        request.setResumeFrom(ctx.param("resumeFrom"));
        request.setSeedViaHac(ctx.boolParam("seedViaHac", true));
        request.setHeadless(ctx.boolParam("headless", false));
        request.setCaptureVideo(ctx.boolParam("captureVideo", true));
        String tests = ctx.param("tests");
        if (StringUtils.hasText(tests)) {
            request.setTests(List.of(tests.split("[,\\s]+")));
        } else {
            request.setTests(List.of());
        }
        PromotionApprovalReq1Response result = promotionApprovalReq910Service.run(request);
        ctx.putRuntime("couponPromoCode", result.getCouponPromoCode());
        if (!result.isOk()) {
            throw new RuntimeException(result.getError() == null ? "ISCCR-23944 Req 9/10 failed" : result.getError());
        }
        return "ISCCR-23944 Req 9/10 passed. screenshots=" + result.getScreenshots()
                + " videos=" + result.getVideos();
    }

    private String runReq1112(ActionExecutionContext ctx) {
        PromotionApprovalReq1Request request = promoRequest(ctx);
        PromotionApprovalReq1Response result = promotionApprovalReq1112Service.run(request);
        ctx.putRuntime("couponPromoCode", result.getCouponPromoCode());
        if (!result.isOk()) {
            throw new RuntimeException(result.getError() == null ? "ISCCR-23944 Req 11/12 failed" : result.getError());
        }
        return "ISCCR-23944 Req 11/12 passed. screenshots=" + result.getScreenshots()
                + " videos=" + result.getVideos();
    }

    private String runReq13(ActionExecutionContext ctx) {
        PromotionApprovalReq1Request request = promoRequest(ctx);
        PromotionApprovalReq1Response result = promotionApprovalReq13Service.run(request);
        ctx.putRuntime("couponPromoCode", result.getCouponPromoCode());
        if (!result.isOk()) {
            throw new RuntimeException(result.getError() == null ? "ISCCR-23944 Req 13 failed" : result.getError());
        }
        return "ISCCR-23944 Req 13 passed. screenshots=" + result.getScreenshots()
                + " videos=" + result.getVideos();
    }

    private String runReq14(ActionExecutionContext ctx) {
        PromotionApprovalReq1Request request = promoRequest(ctx);
        PromotionApprovalReq1Response result = promotionApprovalReq14Service.run(request);
        ctx.putRuntime("couponPromoCode", result.getCouponPromoCode());
        if (!result.isOk()) {
            throw new RuntimeException(result.getError() == null ? "ISCCR-23944 Req 14 failed" : result.getError());
        }
        return "ISCCR-23944 Req 14 passed. screenshots=" + result.getScreenshots()
                + " videos=" + result.getVideos();
    }

    private String runReq1516(ActionExecutionContext ctx) {
        PromotionApprovalReq1Request request = promoRequest(ctx);
        PromotionApprovalReq1Response result = promotionApprovalReq1516Service.run(request);
        ctx.putRuntime("couponPromoCode", result.getCouponPromoCode());
        if (!result.isOk()) {
            throw new RuntimeException(result.getError() == null ? "ISCCR-23944 Req 15/16 failed" : result.getError());
        }
        return "ISCCR-23944 Req 15/16 passed. screenshots=" + result.getScreenshots()
                + " videos=" + result.getVideos();
    }

    private String runReq17(ActionExecutionContext ctx) {
        PromotionApprovalReq1Request request = promoRequest(ctx);
        PromotionApprovalReq1Response result = promotionApprovalReq17Service.run(request);
        ctx.putRuntime("couponPromoCode", result.getCouponPromoCode());
        if (!result.isOk()) {
            throw new RuntimeException(result.getError() == null ? "ISCCR-23944 Req 17 failed" : result.getError());
        }
        return "ISCCR-23944 Req 17 passed. screenshots=" + result.getScreenshots()
                + " videos=" + result.getVideos();
    }

    private String runReq1820(ActionExecutionContext ctx) {
        PromotionApprovalReq1Request request = promoRequest(ctx);
        PromotionApprovalReq1Response result = promotionApprovalReq1820Service.run(request);
        ctx.putRuntime("couponPromoCode", result.getCouponPromoCode());
        if (!result.isOk()) {
            throw new RuntimeException(result.getError() == null ? "ISCCR-23944 Req 18/19/20 failed" : result.getError());
        }
        return "ISCCR-23944 Req 18/19/20 passed. screenshots=" + result.getScreenshots()
                + " videos=" + result.getVideos();
    }

    private PromotionApprovalReq1Request promoRequest(ActionExecutionContext ctx) {
        PromotionApprovalReq1Request request = new PromotionApprovalReq1Request();
        request.setEnv(ctx.param("env", "local"));
        request.setBackofficeUrl(ctx.param("backofficeUrl"));
        request.setMakerUsername(first(ctx.param("makerUsername"), credentials.makerUser(null)));
        request.setMakerPassword(first(ctx.param("makerPassword"), credentials.makerPassword(request.getMakerUsername(), null)));
        request.setOwnerUsername(first(ctx.param("ownerUsername"), credentials.ownerUser(null)));
        request.setOwnerPassword(first(ctx.param("ownerPassword"), credentials.ownerPassword(request.getOwnerUsername(), null)));
        request.setCouponPromoCode(ctx.param("couponPromoCode"));
        request.setNoCouponPromoCode(ctx.param("noCouponPromoCode"));
        request.setResumeFrom(ctx.param("resumeFrom"));
        request.setSeedViaHac(ctx.boolParam("seedViaHac", true));
        request.setHeadless(ctx.boolParam("headless", false));
        request.setCaptureVideo(ctx.boolParam("captureVideo", true));
        String tests = ctx.param("tests");
        if (StringUtils.hasText(tests)) {
            request.setTests(List.of(tests.split("[,\\s]+")));
        } else {
            request.setTests(List.of());
        }
        return request;
    }

    private String first(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return value;
            }
        }
        return "";
    }

    private String openSalesReport(Page page) {
        boolean found = backofficeActions.openSalesReport(page);
        if (!found) {
            throw new com.automationhub.automation.execution.SkipStepException(
                    "G1 sales report is not launchable from Backoffice on this UAT. Assert order DTO via G1_VERIFY_ORDER_DTO instead.");
        }
        return "Opened sales report; BCRS column present";
    }
}
