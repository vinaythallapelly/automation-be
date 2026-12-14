package com.automationhub.automation.execution.occ;

import com.automationhub.commerce.bcrs.BcrsTestData;
import com.automationhub.commerce.bcrs.BcrsTestDataService;
import com.automationhub.automation.execution.ActionCodes;
import com.automationhub.automation.execution.ActionExecutionContext;
import com.automationhub.automation.execution.ActionExecutor;
import com.automationhub.automation.execution.StepRunner;
import com.automationhub.occ.OccClient;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Set;

@Component
@RequiredArgsConstructor
public class OccActionExecutor implements ActionExecutor {

    private final StepRunner stepRunner;
    private final OccClient occClient;
    private final BcrsTestDataService testDataService;

    @Override
    public Set<String> actionCodes() {
        return Set.of(
                ActionCodes.OCC_ADD_TO_CART,
                ActionCodes.OCC_PATCH_QTY,
                ActionCodes.OCC_REMOVE_ENTRY,
                ActionCodes.OCC_GET_CART,
                ActionCodes.OCC_APPLY_PROMO,
                ActionCodes.OCC_APPLY_CR,
                ActionCodes.OCC_APPLY_EVS,
                ActionCodes.OCC_PLACE_ORDER,
                ActionCodes.OCC_CANCEL_ORDER,
                ActionCodes.OCC_GET_ORDER,
                ActionCodes.OCC_VERIFY_BCRS,
                ActionCodes.OCC_VERIFY_PROMO_EXCLUDES_BCRS,
                ActionCodes.OCC_VERIFY_CR_EARN,
                ActionCodes.G1_VERIFY_ORDER_DTO
        );
    }

    @Override
    public void execute(ActionExecutionContext context) {
        stepRunner.runApi(context, () -> dispatch(context.getAction().getActionCode(), context));
    }

    private String dispatch(String code, ActionExecutionContext ctx) {
        return switch (code) {
            case ActionCodes.OCC_ADD_TO_CART -> addToCart(ctx);
            case ActionCodes.OCC_PATCH_QTY -> patchQty(ctx);
            case ActionCodes.OCC_REMOVE_ENTRY -> removeEntry(ctx);
            case ActionCodes.OCC_GET_CART, ActionCodes.OCC_VERIFY_BCRS -> verifyCart(ctx);
            case ActionCodes.OCC_APPLY_PROMO -> applyPromo(ctx);
            case ActionCodes.OCC_APPLY_CR -> applyCr(ctx);
            case ActionCodes.OCC_APPLY_EVS -> applyEvs(ctx);
            case ActionCodes.OCC_PLACE_ORDER -> "OCC place-order is checkout-flow specific; use storefront PLACE_ORDER or supply a captured orderCode.";
            case ActionCodes.OCC_CANCEL_ORDER -> cancelOrder(ctx);
            case ActionCodes.OCC_GET_ORDER, ActionCodes.G1_VERIFY_ORDER_DTO -> getOrder(ctx);
            case ActionCodes.OCC_VERIFY_PROMO_EXCLUDES_BCRS -> verifyPromo(ctx);
            case ActionCodes.OCC_VERIFY_CR_EARN -> verifyCrEarn(ctx);
            default -> throw new IllegalArgumentException("Unsupported OCC action: " + code);
        };
    }

    private String addToCart(ActionExecutionContext ctx) {
        String token = token(ctx);
        String userId = userId(ctx);
        String cartId = cartId(ctx, token, userId);
        String sku = requireSku(ctx);
        int qty = ctx.intParam("qty", 1);
        JsonNode result = occClient.addEntry(token, userId, cartId, sku, qty);
        JsonNode cart = occClient.getCart(token, userId, cartId);
        String resolved = occClient.cartId(cart, userId);
        ctx.putRuntime("cartId", resolved != null ? resolved : cartId);
        ctx.putRuntime("lastCart", occClient.pretty(cart));
        assertBcrsIfRequested(ctx, cart);
        return "Added " + qty + " x " + sku + " to cart " + cartId + "\n" + occClient.pretty(result);
    }

    private String patchQty(ActionExecutionContext ctx) {
        String token = token(ctx);
        String userId = userId(ctx);
        String cartId = requireCart(ctx);
        int entry = ctx.intParam("entryNumber", 0);
        int qty = ctx.intParam("qty", 1);
        JsonNode cart = occClient.patchQty(token, userId, cartId, entry, qty);
        ctx.putRuntime("lastCart", occClient.pretty(cart));
        assertBcrsIfRequested(ctx, cart);
        return "Patched entry " + entry + " qty=" + qty + "\n" + occClient.pretty(cart);
    }

    private String removeEntry(ActionExecutionContext ctx) {
        String token = token(ctx);
        String userId = userId(ctx);
        String cartId = requireCart(ctx);
        int entry = ctx.intParam("entryNumber", 0);
        JsonNode cart = occClient.removeEntry(token, userId, cartId, entry);
        ctx.putRuntime("lastCart", occClient.pretty(cart));
        return "Removed entry " + entry + "\n" + occClient.pretty(cart);
    }

    private String verifyCart(ActionExecutionContext ctx) {
        String token = token(ctx);
        String userId = userId(ctx);
        String cartId = requireCart(ctx);
        JsonNode cart = occClient.getCart(token, userId, cartId);
        ctx.putRuntime("lastCart", occClient.pretty(cart));
        assertBcrsIfRequested(ctx, cart);
        return occClient.pretty(cart);
    }

    private String applyPromo(ActionExecutionContext ctx) {
        String voucher = ctx.param("voucherId");
        if (!StringUtils.hasText(voucher)) {
            throw new RuntimeException("voucherId is required for OCC_APPLY_PROMO");
        }
        JsonNode cart = occClient.applyVoucher(token(ctx), userId(ctx), requireCart(ctx), voucher);
        ctx.putRuntime("lastCart", occClient.pretty(cart));
        return occClient.pretty(cart);
    }

    private String applyCr(ActionExecutionContext ctx) {
        JsonNode cart = occClient.applyCr(token(ctx), userId(ctx), requireCart(ctx), ctx.doubleParam("amount", 0));
        ctx.putRuntime("lastCart", occClient.pretty(cart));
        return occClient.pretty(cart);
    }

    private String applyEvs(ActionExecutionContext ctx) {
        String voucher = ctx.param("voucherId");
        JsonNode cart = occClient.applyVoucher(token(ctx), userId(ctx), requireCart(ctx), voucher);
        ctx.putRuntime("lastCart", occClient.pretty(cart));
        return occClient.pretty(cart);
    }

    private String cancelOrder(ActionExecutionContext ctx) {
        String orderCode = requireOrder(ctx);
        JsonNode result = occClient.cancelOrder(token(ctx), userId(ctx), orderCode);
        return "Cancelled " + orderCode + "\n" + occClient.pretty(result);
    }

    private String getOrder(ActionExecutionContext ctx) {
        String orderCode = requireOrder(ctx);
        JsonNode order = occClient.getOrder(token(ctx), userId(ctx), orderCode);
        ctx.putRuntime("lastOrder", occClient.pretty(order));
        double totalBcrs = occClient.money(order, "totalBcrsAmount");
        double totalPrice = occClient.money(order, "totalPrice");
        if (ctx.boolParam("expectBcrs", true) && totalBcrs <= 0) {
            throw new RuntimeException("Order " + orderCode + " totalBcrsAmount was " + totalBcrs);
        }
        return "order=" + orderCode + " totalBcrsAmount=" + totalBcrs + " totalPrice(product-only)=" + totalPrice
                + "\n" + occClient.pretty(order);
    }

    private String verifyPromo(ActionExecutionContext ctx) {
        JsonNode cart = occClient.getCart(token(ctx), userId(ctx), requireCart(ctx));
        double subtotal = occClient.money(cart, "subTotal");
        double bcrs = occClient.money(cart, "totalBcrsAmount");
        double minSpend = ctx.doubleParam("promoMinSpend", testDataService.data().getPromoMinSpend());
        boolean expectEligible = ctx.boolParam("expectPromo", false);
        boolean applied = cart.has("appliedOrderPromotions") && cart.get("appliedOrderPromotions").isArray()
                && cart.get("appliedOrderPromotions").size() > 0;
        if (subtotal + 0.001 < minSpend && applied && !expectEligible) {
            throw new RuntimeException("Promo applied using BCRS towards min spend. subtotal=" + subtotal + " bcrs=" + bcrs);
        }
        if (expectEligible && !applied) {
            throw new RuntimeException("Promo expected but not applied. subtotal=" + subtotal + " bcrs=" + bcrs);
        }
        return "Promo applied=" + applied + " subtotal=" + subtotal + " bcrs=" + bcrs + " minSpend=" + minSpend;
    }

    private String verifyCrEarn(ActionExecutionContext ctx) {
        JsonNode cart = occClient.getCart(token(ctx), userId(ctx), requireCart(ctx));
        double subtotal = occClient.money(cart, "subTotal");
        double bcrs = occClient.money(cart, "totalBcrsAmount");
        double crPoints = cart.has("crPoints") ? cart.get("crPoints").asDouble() : 0d;
        if (bcrs > 0 && crPoints > subtotal + 0.01) {
            throw new RuntimeException("CR earn appears to include BCRS. crPoints=" + crPoints + " subtotal=" + subtotal);
        }
        return "CR earn crPoints=" + crPoints + " subtotal=" + subtotal + " bcrs=" + bcrs;
    }

    private void assertBcrsIfRequested(ActionExecutionContext ctx, JsonNode cart) {
        if (!ctx.boolParam("assertBcrs", true)) {
            return;
        }
        double actual = occClient.money(cart, "totalBcrsAmount");
        int qty = ctx.intParam("qty", -1);
        BcrsTestData.Sku sku = testDataService.resolveSku(ctx);
        if (qty > 0 && sku.getBcrsDepositAmount() > 0) {
            double expected = round2(sku.getBcrsDepositAmount() * qty);
            if (Math.abs(expected - actual) > 0.009) {
                throw new RuntimeException("Cart totalBcrsAmount expected " + expected + " (deposit "
                        + sku.getBcrsDepositAmount() + " x qty " + qty + ") actual=" + actual
                        + "\n" + occClient.pretty(cart));
            }
        } else if (ctx.boolParam("expectBcrs", true) && actual <= 0) {
            throw new RuntimeException("Cart totalBcrsAmount was " + actual + "\n" + occClient.pretty(cart));
        }
        JsonNode entries = cart.get("entries");
        if (entries != null && entries.isArray() && entries.size() > 0) {
            JsonNode first = entries.get(0);
            if (first.has("bcrsEntry")) {
                ctx.putRuntime("bcrsEntry", first.get("bcrsEntry").asBoolean());
            }
        }
        ctx.putRuntime("totalBcrsAmount", actual);
    }

    private String token(ActionExecutionContext ctx) {
        Object existing = ctx.runtimeValue("occToken");
        if (existing != null) {
            return String.valueOf(existing);
        }
        String token = occClient.token();
        ctx.putRuntime("occToken", token);
        return token;
    }

    private String userId(ActionExecutionContext ctx) {
        String userId = ctx.param("userId");
        if (StringUtils.hasText(userId)) {
            return userId;
        }
        Object runtime = ctx.runtimeValue("userId");
        return runtime != null ? String.valueOf(runtime) : "anonymous";
    }

    private String cartId(ActionExecutionContext ctx, String token, String userId) {
        Object existing = ctx.runtimeValue("cartId");
        if (existing != null) {
            return String.valueOf(existing);
        }
        String fromParam = ctx.param("cartId");
        if (StringUtils.hasText(fromParam)) {
            return fromParam;
        }
        JsonNode cart = occClient.createCart(token, userId);
        String id = occClient.cartId(cart, userId);
        ctx.putRuntime("cartId", id);
        return id;
    }

    private String requireCart(ActionExecutionContext ctx) {
        Object existing = ctx.runtimeValue("cartId");
        if (existing == null) {
            existing = ctx.param("cartId");
        }
        if (existing == null || !StringUtils.hasText(String.valueOf(existing))) {
            throw new RuntimeException("cartId is required. Run OCC_ADD_TO_CART first.");
        }
        return String.valueOf(existing);
    }

    private String requireOrder(ActionExecutionContext ctx) {
        String orderCode = ctx.param("orderCode");
        if (!StringUtils.hasText(orderCode) && ctx.runtimeValue("orderCode") != null) {
            orderCode = String.valueOf(ctx.runtimeValue("orderCode"));
        }
        if (!StringUtils.hasText(orderCode)) {
            throw new RuntimeException("orderCode is required");
        }
        return orderCode;
    }

    private String requireSku(ActionExecutionContext ctx) {
        String sku = testDataService.resolveSkuCode(ctx);
        if (!StringUtils.hasText(sku)) {
            throw new RuntimeException("provision TREX-synced BCRS offer: no SKU for OCC add-to-cart.");
        }
        return sku;
    }

    private double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
