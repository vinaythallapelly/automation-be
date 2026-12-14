package com.automationhub.automation.execution.storefront;

import com.automationhub.commerce.bcrs.BcrsCartOptions;
import com.automationhub.commerce.bcrs.BcrsPlpProductParser;
import com.automationhub.commerce.bcrs.BcrsTestDataService;
import com.automationhub.config.UatCredentialResolver;
import com.automationhub.config.UatProperties;
import com.automationhub.automation.execution.ActionCodes;
import com.automationhub.automation.execution.ActionExecutionContext;
import com.automationhub.automation.execution.ActionExecutor;
import com.automationhub.automation.execution.StepRunner;
import com.automationhub.playwright.actions.storefront.BcrsCartStorefrontVerifier;
import com.automationhub.playwright.actions.storefront.BcrsPdpStorefrontVerifier;
import com.automationhub.playwright.actions.storefront.BcrsPlpStorefrontVerifier;
import com.automationhub.playwright.actions.storefront.StorefrontActions;
import com.microsoft.playwright.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Set;

@Component
@RequiredArgsConstructor
public class StorefrontActionExecutor implements ActionExecutor {

    private static final String PAGE = "storefront";

    private final StepRunner stepRunner;
    private final StorefrontActions storefrontActions;
    private final BcrsPlpStorefrontVerifier plpVerifier;
    private final BcrsPdpStorefrontVerifier pdpVerifier;
    private final BcrsCartStorefrontVerifier cartVerifier;
    private final BcrsTestDataService testDataService;
    private final UatProperties uatProperties;
    private final UatCredentialResolver credentials;

    @Override
    public Set<String> actionCodes() {
        return Set.of(
                ActionCodes.OPEN_STOREFRONT,
                ActionCodes.LOGIN_STOREFRONT,
                ActionCodes.SET_COLLECTION_MODE,
                ActionCodes.OPEN_PDP,
                ActionCodes.OPEN_PLP,
                ActionCodes.VERIFY_BCRS_PDP,
                ActionCodes.VERIFY_BCRS_PLP,
                ActionCodes.VERIFY_BCRS_CART,
                ActionCodes.CLICK_LEARN_MORE_FAQ,
                ActionCodes.ADD_TO_CART,
                ActionCodes.SET_PDP_QTY,
                ActionCodes.UPDATE_CART_QTY,
                ActionCodes.REMOVE_CART_ITEM,
                ActionCodes.APPLY_PROMO_CODE,
                ActionCodes.APPLY_CR,
                ActionCodes.VERIFY_CART_BCRS,
                ActionCodes.VERIFY_MINICART_BCRS,
                ActionCodes.VERIFY_CHECKOUT_BCRS,
                ActionCodes.VERIFY_PROMO_EXCLUDES_BCRS,
                ActionCodes.VERIFY_CR_EARN,
                ActionCodes.VERIFY_PAYABLE_INCLUDES_BCRS,
                ActionCodes.PLACE_ORDER,
                ActionCodes.CANCEL_ORDER,
                ActionCodes.VERIFY_ORDER_DETAILS_BCRS
        );
    }

    @Override
    public void execute(ActionExecutionContext context) {
        String code = context.getAction().getActionCode();
        stepRunner.runUi(context, PAGE, page -> dispatch(code, context, page));
    }

    private String dispatch(String code, ActionExecutionContext ctx, Page page) {
        return switch (code) {
            case ActionCodes.OPEN_STOREFRONT -> openHome(ctx, page);
            case ActionCodes.LOGIN_STOREFRONT -> login(ctx, page);
            case ActionCodes.SET_COLLECTION_MODE -> openHome(ctx, page);
            case ActionCodes.OPEN_PDP -> openPdp(ctx, page);
            case ActionCodes.OPEN_PLP -> openPlp(ctx, page);
            case ActionCodes.VERIFY_BCRS_PDP -> verifyPdp(ctx, page);
            case ActionCodes.VERIFY_BCRS_PLP -> verifyPlp(ctx, page);
            case ActionCodes.VERIFY_BCRS_CART -> verifyBcrsCart(ctx, page);
            case ActionCodes.CLICK_LEARN_MORE_FAQ -> clickLearnMore(page);
            case ActionCodes.SET_PDP_QTY -> setPdpQty(ctx, page);
            case ActionCodes.ADD_TO_CART -> addToCart(ctx, page);
            case ActionCodes.UPDATE_CART_QTY -> updateCartQty(ctx, page);
            case ActionCodes.REMOVE_CART_ITEM -> removeCartItem(ctx, page);
            case ActionCodes.APPLY_PROMO_CODE -> applyPromo(ctx, page);
            case ActionCodes.APPLY_CR -> applyCr(page);
            case ActionCodes.VERIFY_CART_BCRS -> verifyCart(ctx, page);
            case ActionCodes.VERIFY_MINICART_BCRS -> verifyMiniCart(ctx, page);
            case ActionCodes.VERIFY_CHECKOUT_BCRS -> verifyCheckout(ctx, page);
            case ActionCodes.VERIFY_PROMO_EXCLUDES_BCRS -> verifyPromo(ctx, page);
            case ActionCodes.VERIFY_CR_EARN -> verifyCrEarn(ctx, page);
            case ActionCodes.VERIFY_PAYABLE_INCLUDES_BCRS -> verifyPayable(ctx, page);
            case ActionCodes.PLACE_ORDER -> placeOrder(ctx, page);
            case ActionCodes.CANCEL_ORDER -> cancelOrder(ctx, page);
            case ActionCodes.VERIFY_ORDER_DETAILS_BCRS -> verifyOrderDetails(ctx, page);
            default -> throw new IllegalArgumentException("Unsupported storefront action: " + code);
        };
    }

    private String openHome(ActionExecutionContext ctx, Page page) {
        String mode = ctx.param("cmode", uatProperties.getStorefront().getCollectionMode());
        String locale = BcrsPlpProductParser.normalizeLocale(ctx.param("locale", "en"));
        String url = storefrontActions.homeUrl(mode, locale);
        storefrontActions.openStorefront(page, url);
        try {
            storefrontActions.findSearchBox(page);
        } catch (Exception ignored) {
            page.waitForTimeout(2000);
            storefrontActions.findSearchBox(page);
        }
        ctx.putRuntime("collectionMode", mode);
        return "Opened storefront " + url;
    }

    private String login(ActionExecutionContext ctx, Page page) {
        String user = credentials.storefrontUser(ctx.getRun());
        String password = credentials.storefrontPassword(ctx.getRun());
        if (!StringUtils.hasText(user) || !StringUtils.hasText(password)) {
            throw new RuntimeException("Storefront credentials missing. Set storefrontUsername/storefrontPassword on the Postman run, or UAT_STOREFRONT_USER / UAT_STOREFRONT_PASSWORD.");
        }
        storefrontActions.login(page, user, password);
        return "Logged in as " + user;
    }

    private String openPdp(ActionExecutionContext ctx, Page page) {
        String sku = requireSku(ctx);
        String locale = ctx.param("locale", "en");
        storefrontActions.openStorefront(page, storefrontActions.productUrl(sku, locale));
        return "Opened PDP for " + sku + " locale=" + locale;
    }

    private String openPlp(ActionExecutionContext ctx, Page page) {
        String sku = requireSku(ctx);
        String locale = ctx.param("locale", "en");
        storefrontActions.openStorefront(page, storefrontActions.searchUrl(sku, locale));
        return "Opened PLP/search for " + sku;
    }

    private String verifyPdp(ActionExecutionContext ctx, Page page) {
        boolean expectVisible = ctx.boolParam("expectVisible", true);
        if (!expectVisible) {
            boolean visible = storefrontActions.bcrsVisible(page);
            if (visible) {
                throw new RuntimeException("PDP BCRS was visible but expected hidden. text="
                        + storefrontActions.firstBcrsText(page));
            }
            return "PDP BCRS hidden as expected";
        }
        java.util.List<String> codes = testDataService.plpProductCodes(ctx);
        if (codes.isEmpty()) {
            String sku = testDataService.resolveSkuCode(ctx);
            if (StringUtils.hasText(sku)) {
                codes = java.util.List.of(sku);
            }
        }
        return pdpVerifier.verifyProducts(page, codes,
                BcrsPlpProductParser.normalizeLocale(ctx.param("locale", "en")),
                ctx.getRun().getRunId(), ctx.getStep().getRunStepId(), ctx.getStep(),
                testDataService.sapOffers(ctx));
    }

    private String verifyBcrsCart(ActionExecutionContext ctx, Page page) {
        var run = ctx.getRun();
        BcrsCartOptions options = BcrsCartOptions.parse(
                run != null ? run.getCartOperations() : ctx.param("cartOperations"),
                run != null ? run.getCartAddQty() : null,
                run != null ? run.getCartIncreaseQty() : null,
                run != null ? run.getCartDecreaseQty() : null,
                run != null ? run.getCartCollection() : ctx.param("cartCollection"),
                run != null ? run.getCartPlaceOrder() : null);
        java.util.List<String> codes = testDataService.plpProductCodes(ctx);
        if (codes.isEmpty()) {
            String sku = testDataService.resolveSkuCode(ctx);
            if (StringUtils.hasText(sku)) {
                codes = java.util.List.of(sku);
            }
        }
        return cartVerifier.verifyCart(page, codes, testDataService.sapOffers(ctx),
                BcrsPlpProductParser.normalizeLocale(ctx.param("locale", "en")),
                options, testDataService.checkout(),
                ctx.getRun().getRunId(), ctx.getStep().getRunStepId(), ctx.getStep());
    }

    private String verifyPlp(ActionExecutionContext ctx, Page page) {
        boolean expectVisible = ctx.boolParam("expectVisible", true);
        if (!expectVisible) {
            String sku = testDataService.resolveSkuCode(ctx);
            if (StringUtils.hasText(sku)) {
                storefrontActions.openStorefront(page, storefrontActions.searchUrl(sku, ctx.param("locale", "en")));
            }
            boolean logo = storefrontActions.bcrsLogoOnProductCard(page);
            if (logo) {
                throw new RuntimeException("PLP BCRS logo was visible but enableBcrs/off was expected to hide it");
            }
            return "PLP BCRS logo hidden as expected";
        }
        return plpVerifier.verifyProducts(page, testDataService.plpProductCodes(ctx),
                BcrsPlpProductParser.normalizeLocale(ctx.param("locale", "en")),
                ctx.getRun().getRunId(), ctx.getStep().getRunStepId(), ctx.getStep());
    }

    private String clickLearnMore(Page page) {
        storefrontActions.clickLearnMore(page);
        page.waitForTimeout(1000);
        boolean faq = page.url().toLowerCase().contains("faq") || page.getByText("FAQ").count() > 0;
        if (!faq) {
            throw new RuntimeException("Learn More did not open FAQ. url=" + page.url());
        }
        return "FAQ opened via Learn More: " + page.url();
    }

    private String addToCart(ActionExecutionContext ctx, Page page) {
        int qty = ctx.intParam("qty", 1);
        if (qty > 1) {
            storefrontActions.setPdpQty(page, qty);
        }
        storefrontActions.addToCart(page);
        return "Added to cart qty=" + qty;
    }

    private String setPdpQty(ActionExecutionContext ctx, Page page) {
        int qty = ctx.intParam("qty", 1);
        storefrontActions.setPdpQty(page, qty);
        return "Set PDP qty=" + qty;
    }

    private String updateCartQty(ActionExecutionContext ctx, Page page) {
        storefrontActions.openStorefront(page, storefrontActions.cartUrl(ctx.param("locale", "en")));
        int qty = ctx.intParam("qty", 1);
        storefrontActions.updateCartQty(page, qty);
        return assertBcrsAmount(ctx, page, "cart-after-qty-" + qty);
    }

    private String removeCartItem(ActionExecutionContext ctx, Page page) {
        storefrontActions.openStorefront(page, storefrontActions.cartUrl(ctx.param("locale", "en")));
        storefrontActions.removeCartItem(page);
        return "Removed cart item. BCRS text=" + storefrontActions.firstBcrsText(page);
    }

    private String applyPromo(ActionExecutionContext ctx, Page page) {
        String code = ctx.param("voucherId");
        if (!org.springframework.util.StringUtils.hasText(code)) {
            throw new RuntimeException("voucherId is required for APPLY_PROMO_CODE");
        }
        storefrontActions.openStorefront(page, storefrontActions.cartUrl(ctx.param("locale", "en")));
        storefrontActions.applyPromoCode(page, code);
        return "Applied promo " + code + " applied=" + storefrontActions.promoApplied(page);
    }

    private String applyCr(Page page) {
        storefrontActions.applyCr(page);
        return "Clicked Changi Rewards on checkout";
    }

    private String verifyPromo(ActionExecutionContext ctx, Page page) {
        storefrontActions.openStorefront(page, storefrontActions.checkoutUrl(ctx.param("locale", "en")));
        boolean expectPromo = ctx.boolParam("expectPromo", false);
        boolean applied = storefrontActions.promoApplied(page);
        if (expectPromo != applied) {
            throw new RuntimeException("Promo applied=" + applied + " expected=" + expectPromo
                    + " BCRS=" + storefrontActions.firstBcrsText(page));
        }
        return "Promo applied=" + applied + " BCRS=" + storefrontActions.firstBcrsText(page);
    }

    private String verifyCrEarn(ActionExecutionContext ctx, Page page) {
        storefrontActions.openStorefront(page, storefrontActions.checkoutUrl(ctx.param("locale", "en")));
        boolean bcrs = storefrontActions.bcrsVisible(page);
        boolean cr = page.getByText("Changi Rewards").count() > 0 || page.getByText("CR").count() > 0;
        if (!bcrs) {
            throw new RuntimeException("Expected BCRS line while checking CR earn exclusion");
        }
        return "BCRS visible=" + bcrs + " CR section present=" + cr;
    }

    private String verifyPayable(ActionExecutionContext ctx, Page page) {
        storefrontActions.openStorefront(page, storefrontActions.checkoutUrl(ctx.param("locale", "en")));
        if (!storefrontActions.payableMentionsBcrs(page)) {
            throw new RuntimeException("Checkout payable did not include a BCRS line");
        }
        return "Checkout payable includes BCRS: " + storefrontActions.firstBcrsText(page);
    }

    private String placeOrder(ActionExecutionContext ctx, Page page) {
        storefrontActions.openStorefront(page, storefrontActions.checkoutUrl(ctx.param("locale", "en")));
        String orderCode = storefrontActions.placeOrder(page);
        ctx.putRuntime("orderCode", orderCode);
        return "Placed order, captured=" + orderCode;
    }

    private String cancelOrder(ActionExecutionContext ctx, Page page) {
        String orderCode = ctx.param("orderCode");
        if (!org.springframework.util.StringUtils.hasText(orderCode) && ctx.runtimeValue("orderCode") != null) {
            orderCode = String.valueOf(ctx.runtimeValue("orderCode"));
        }
        if (org.springframework.util.StringUtils.hasText(orderCode)) {
            storefrontActions.openStorefront(page, storefrontActions.orderDetailsUrl(orderCode, ctx.param("locale", "en")));
        }
        storefrontActions.cancelOrder(page);
        return "Cancelled order " + orderCode;
    }

    private String verifyCart(ActionExecutionContext ctx, Page page) {
        storefrontActions.openStorefront(page, storefrontActions.cartUrl(ctx.param("locale", "en")));
        return assertBcrsAmount(ctx, page, "cart");
    }

    private String verifyMiniCart(ActionExecutionContext ctx, Page page) {
        LocatorOrOpenMiniCart(page);
        return assertBcrsAmount(ctx, page, "mini-cart");
    }

    private void LocatorOrOpenMiniCart(Page page) {
        if (page.locator("[data-testid='mini-cart'], .mini-cart, button:has-text('Cart')").count() > 0) {
            page.locator("[data-testid='mini-cart'], .mini-cart, button:has-text('Cart')").first().click();
            page.waitForTimeout(500);
        }
    }

    private String verifyCheckout(ActionExecutionContext ctx, Page page) {
        storefrontActions.openStorefront(page, storefrontActions.checkoutUrl(ctx.param("locale", "en")));
        return assertBcrsAmount(ctx, page, "checkout");
    }

    private String verifyOrderDetails(ActionExecutionContext ctx, Page page) {
        String orderCode = ctx.param("orderCode");
        if (!StringUtils.hasText(orderCode) && ctx.runtimeValue("orderCode") != null) {
            orderCode = String.valueOf(ctx.runtimeValue("orderCode"));
        }
        if (!StringUtils.hasText(orderCode)) {
            throw new RuntimeException("orderCode is required for VERIFY_ORDER_DETAILS_BCRS");
        }
        storefrontActions.openStorefront(page, storefrontActions.orderDetailsUrl(orderCode, ctx.param("locale", "en")));
        return assertBcrsAmount(ctx, page, "order-details");
    }

    private String assertBcrsAmount(ActionExecutionContext ctx, Page page, String surface) {
        boolean expectVisible = ctx.boolParam("expectVisible", true);
        boolean visible = storefrontActions.bcrsVisible(page);
        if (expectVisible != visible) {
            throw new RuntimeException(surface + " BCRS expected=" + expectVisible + " actual=" + visible
                    + " text=" + storefrontActions.firstBcrsText(page));
        }
        return surface + " BCRS visible=" + visible + " text=" + storefrontActions.firstBcrsText(page);
    }

    private String requireSku(ActionExecutionContext ctx) {
        String sku = testDataService.resolveSkuCode(ctx);
        if (!StringUtils.hasText(sku)) {
            throw new RuntimeException("provision TREX-synced BCRS offer: no SKU configured for skuKey="
                    + ctx.param("skuKey", "bcrsYes")
                    + ". Run RESOLVE_BCRS_SKUS after HAC login, or set bcrs-uat2.json sku codes.");
        }
        return sku;
    }
}
