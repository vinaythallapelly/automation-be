package com.automationhub.playwright.actions.storefront;

import com.automationhub.commerce.bcrs.BcrsCartOptions;
import com.automationhub.commerce.bcrs.BcrsPdpInventory;
import com.automationhub.commerce.bcrs.BcrsPlpProductParser;
import com.automationhub.commerce.bcrs.BcrsSapOffer;
import com.automationhub.commerce.bcrs.BcrsTestData;
import com.automationhub.config.UatProperties;
import com.automationhub.automation.run.RunStep;
import com.automationhub.playwright.util.ScreenshotUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.microsoft.playwright.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

@Component
@RequiredArgsConstructor
public class BcrsCartStorefrontVerifier {

    private final StorefrontActions storefrontActions;
    private final CheckoutActions checkoutActions;
    private final ObjectMapper objectMapper;
    private final ScreenshotUtil screenshotUtil;
    private final UatProperties uatProperties;

    public String verifyCart(Page page, List<String> productCodes, List<BcrsSapOffer> sapOffers,
                             String locale, BcrsCartOptions options, BcrsTestData.Checkout checkout,
                             String runId, String runStepId, RunStep step) {
        if (productCodes == null || productCodes.isEmpty()) {
            throw new RuntimeException("No BCRS MP numbers for cart. Enter an MP in the run UI or run RESOLVE_BCRS_PLP_PRODUCTS.");
        }
        if (options == null) {
            options = BcrsCartOptions.parse(null, null, null, null, null, true);
        }
        String loc = BcrsPlpProductParser.normalizeLocale(locale);
        String productCode = productCodes.get(0);
        BcrsSapOffer sap = sapOfferFor(sapOffers, productCode);
        ArrayNode evidence = objectMapper.createArrayNode();
        ObjectNode row = objectMapper.createObjectNode();
        row.put("productCode", productCode);
        row.put("locale", loc);
        row.put("cartOps", options.summary());
        if (sap != null) {
            row.put("sapEligibleForBcrs", sap.isEligibleForBcrs());
            if (sap.getBcrsDepositAmount() != null) {
                row.put("sapBcrsDepositAmount", sap.getBcrsDepositAmount());
            }
        }
        if (options.includePlace()) {
            checkoutActions.loginShopper(page,
                    checkout != null ? checkout : new BcrsTestData.Checkout());
        }
        storefrontActions.searchAndOpenPdp(page, productCode);
        storefrontActions.selectCollection(page, options.collectionDataTestId());
        if (options.addQty() > 1) {
            storefrontActions.setPdpQty(page, options.addQty());
        }
        storefrontActions.addToCart(page);
        storefrontActions.openCart(page, loc);

        List<String> lines = new ArrayList<>();
        RuntimeException failure = null;
        if (options.includeAdd()) {
            ObjectNode op = runOp(page, "add", options.addQty(), sap, true, runId, runStepId, step, row);
            evidence.add(op);
            lines.add(formatOp(op));
            if (op.hasNonNull("failReason")) {
                failure = new RuntimeException(op.path("failReason").asText());
            }
        }
        if (failure == null && options.includeIncrease()) {
            storefrontActions.updateCartQty(page, options.increaseQty());
            page.waitForTimeout(uatProperties.getPlaywrightEvidencePauseMs());
            ObjectNode op = runOp(page, "increase", options.increaseQty(), sap, true, runId, runStepId, step, row);
            evidence.add(op);
            lines.add(formatOp(op));
            if (op.hasNonNull("failReason")) {
                failure = new RuntimeException(op.path("failReason").asText());
            }
        }
        if (failure == null && options.includeDecrease()) {
            storefrontActions.updateCartQty(page, options.decreaseQty());
            page.waitForTimeout(uatProperties.getPlaywrightEvidencePauseMs());
            ObjectNode op = runOp(page, "decrease", options.decreaseQty(), sap, true, runId, runStepId, step, row);
            evidence.add(op);
            lines.add(formatOp(op));
            if (op.hasNonNull("failReason")) {
                failure = new RuntimeException(op.path("failReason").asText());
            }
        }
        if (failure == null && options.includeRemove()) {
            storefrontActions.removeCartItem(page);
            page.waitForTimeout(uatProperties.getPlaywrightEvidencePauseMs());
            ObjectNode op = runOp(page, "remove", 0, sap, false, runId, runStepId, step, row);
            evidence.add(op);
            lines.add(formatOp(op));
            if (op.hasNonNull("failReason")) {
                failure = new RuntimeException(op.path("failReason").asText());
            }
        }
        if (failure == null && options.includePlace()) {
            ObjectNode op = placeOrder(page, loc, options,
                    checkout != null ? checkout : new BcrsTestData.Checkout(),
                    runId, runStepId, step, row);
            evidence.add(op);
            lines.add(formatOp(op));
            if (op.hasNonNull("failReason")) {
                failure = new RuntimeException(op.path("failReason").asText());
            }
        }

        row.set("operations", evidence);
        String jsonPath = writeEvidence(runId, runStepId, row);
        String summary = String.join("\n", lines);
        if (StringUtils.hasText(jsonPath)) {
            summary = summary + "\nevidenceJson=" + jsonPath;
        }
        if (failure != null) {
            throw new RuntimeException(summary + "\n" + failure.getMessage(), failure);
        }
        if (lines.isEmpty()) {
            throw new RuntimeException("No cart operations selected. Choose add, increase, decrease, and/or remove.");
        }
        return summary;
    }

    private ObjectNode runOp(Page page, String op, int qty, BcrsSapOffer sap, boolean expectVisible,
                             String runId, String runStepId, RunStep step, ObjectNode parent) {
        ObjectNode row = objectMapper.createObjectNode();
        row.put("op", op);
        row.put("qty", qty);
        row.put("pageUrl", page.url());
        String ui = storefrontActions.cartBcrsText(page);
        row.put("depositLineText", ui);
        boolean visible = storefrontActions.bcrsVisible(page) || StringUtils.hasText(ui);
        row.put("bcrsVisible", visible);
        if (expectVisible) {
            boolean match = BcrsPdpInventory.uiMatchesSap(ui, sap, qty);
            row.put("uiMatchesSap", match);
            if (sap == null) {
                row.put("failReason", "No SAP DB BCRS Offer values for cart " + op);
            } else if (!visible) {
                row.put("failReason", "Cart BCRS line missing after " + op + " qty=" + qty + " ui=" + ui);
            } else if (!match) {
                row.put("failReason", "Cart UI BCRS did not match SAP after " + op
                        + " qty=" + qty + " sap=" + sap.getBcrsDepositAmount() + " ui=" + ui);
            }
        } else if (visible) {
            row.put("failReason", "Cart still showed BCRS after remove. ui=" + ui);
        } else {
            row.put("uiMatchesSap", true);
        }
        String screenshot = screenshotUtil.captureNamed(page, runId, runStepId + "-cart-" + op, false);
        if (StringUtils.hasText(screenshot)) {
            row.put("screenshotPath", screenshot);
            parent.put("screenshotPath", screenshot);
            if (step != null) {
                step.setScreenshotPath(screenshot);
            }
        }
        page.waitForTimeout(Math.max(1_000, uatProperties.getPlaywrightEvidencePauseMs()));
        return row;
    }

    private ObjectNode placeOrder(Page page, String locale, BcrsCartOptions options,
                                  BcrsTestData.Checkout checkout, String runId, String runStepId,
                                  RunStep step, ObjectNode parent) {
        ObjectNode row = objectMapper.createObjectNode();
        row.put("op", "place");
        row.put("collection", options.collection());
        try {
            storefrontActions.openCheckout(page, locale);
            checkoutActions.saveAndContinue(page);
            if (options.needsFlight()) {
                checkoutActions.fillFlightDetails(page, checkout);
            }
            if (BcrsCartOptions.ARRIVAL.equals(options.collection())
                    || BcrsCartOptions.DEPARTURE.equals(options.collection())) {
                checkoutActions.saveAndContinue(page);
            }
            if (options.needsHomeDelivery()) {
                checkoutActions.selectDeliveryOption(page);
                checkoutActions.addNewAddress(page, checkout);
                checkoutActions.saveAndContinue(page);
            }
            checkoutActions.completeCreditCardPayment(page, checkout);
            checkoutActions.completeOtp(page, checkout);
            String confirmation = checkoutActions.waitForOrderConfirmation(page);
            row.put("pageUrl", confirmation);
            row.put("orderUrl", confirmation);
            row.put("uiMatchesSap", true);
        } catch (RuntimeException ex) {
            row.put("pageUrl", page.url());
            row.put("failReason", "Place order failed (" + options.collection() + "): " + ex.getMessage());
        }
        String screenshot = screenshotUtil.captureNamed(page, runId, runStepId + "-cart-place", false);
        if (StringUtils.hasText(screenshot)) {
            row.put("screenshotPath", screenshot);
            parent.put("screenshotPath", screenshot);
            if (step != null) {
                step.setScreenshotPath(screenshot);
            }
        }
        return row;
    }

    private BcrsSapOffer sapOfferFor(List<BcrsSapOffer> sapOffers, String productCode) {
        if (sapOffers == null || !StringUtils.hasText(productCode)) {
            return null;
        }
        for (BcrsSapOffer offer : sapOffers) {
            if (offer != null && productCode.equalsIgnoreCase(offer.getProductCode())) {
                return offer;
            }
        }
        return sapOffers.isEmpty() ? null : sapOffers.get(0);
    }

    private String formatOp(ObjectNode row) {
        String line = row.path("op").asText()
                + " qty=" + row.path("qty").asInt()
                + " bcrsVisible=" + row.path("bcrsVisible").asBoolean()
                + " uiMatchesSap=" + row.path("uiMatchesSap").asBoolean()
                + " ui=" + row.path("depositLineText").asText("");
        if (row.hasNonNull("failReason")) {
            line = line + " FAIL=" + row.path("failReason").asText();
        }
        return line;
    }

    private String writeEvidence(String runId, String runStepId, ObjectNode evidence) {
        if (!StringUtils.hasText(runId) || !StringUtils.hasText(runStepId)) {
            return "";
        }
        String relative = "artifacts/logs/" + runId + "/" + runStepId + "-bcrs-cart.json";
        try {
            Path dest = Paths.get(relative);
            Files.createDirectories(dest.getParent());
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(dest.toFile(), evidence);
            return relative;
        } catch (Exception ex) {
            return "";
        }
    }
}
