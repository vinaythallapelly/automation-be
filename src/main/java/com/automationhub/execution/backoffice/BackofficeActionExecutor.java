package com.automationhub.execution.backoffice;

import com.automationhub.bcrs.BcrsTestDataService;
import com.automationhub.config.UatCredentialResolver;
import com.automationhub.execution.ActionCodes;
import com.automationhub.execution.ActionExecutionContext;
import com.automationhub.execution.ActionExecutor;
import com.automationhub.execution.StepRunner;
import com.automationhub.playwright.actions.BackofficeActions;
import com.microsoft.playwright.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Set;

@Component
@RequiredArgsConstructor
public class BackofficeActionExecutor implements ActionExecutor {

    private static final String PAGE = "backoffice";

    private final StepRunner stepRunner;
    private final BackofficeActions backofficeActions;
    private final BcrsTestDataService testDataService;
    private final UatCredentialResolver credentials;

    @Override
    public Set<String> actionCodes() {
        return Set.of(
                ActionCodes.OPEN_BACKOFFICE,
                ActionCodes.BO_LOGIN,
                ActionCodes.BO_OPEN_OFFER,
                ActionCodes.BO_VERIFY_OFFER_BCRS,
                ActionCodes.BO_CREATE_RETURN,
                ActionCodes.BO_OPEN_SALES_REPORT
        );
    }

    @Override
    public void execute(ActionExecutionContext context) {
        String code = context.getAction().getActionCode();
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

    private String openSalesReport(Page page) {
        boolean found = backofficeActions.openSalesReport(page);
        if (!found) {
            throw new com.automationhub.execution.SkipStepException(
                    "G1 sales report is not launchable from Backoffice on this UAT. Assert order DTO via G1_VERIFY_ORDER_DTO instead.");
        }
        return "Opened sales report; BCRS column present";
    }
}
