package com.automationhub.playwright.actions.storefront;

import com.automationhub.commerce.bcrs.BcrsPdpInventory;
import com.automationhub.commerce.bcrs.BcrsPlpProductParser;
import com.automationhub.commerce.bcrs.BcrsSapOffer;
import com.automationhub.config.UatProperties;
import com.automationhub.automation.run.RunStep;
import com.automationhub.playwright.util.ScreenshotUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Response;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

@Component
@RequiredArgsConstructor
public class BcrsPdpStorefrontVerifier {

    private final StorefrontActions storefrontActions;
    private final ObjectMapper objectMapper;
    private final ScreenshotUtil screenshotUtil;
    private final UatProperties uatProperties;

    public String verifyProducts(Page page, List<String> productCodes, String locale,
                                 String runId, String runStepId, RunStep step,
                                 List<BcrsSapOffer> sapOffers) {
        if (productCodes == null || productCodes.isEmpty()) {
            throw new RuntimeException("No BCRS MP numbers for PDP. Enter an MP in the run UI or run RESOLVE_BCRS_PLP_PRODUCTS.");
        }
        String loc = BcrsPlpProductParser.normalizeLocale(locale);
        ArrayNode evidence = objectMapper.createArrayNode();
        List<String> lines = new ArrayList<>();
        RuntimeException failure = null;
        for (int i = 0; i < productCodes.size(); i++) {
            if (i > 0) {
                page.waitForTimeout(uatProperties.getPlaywrightEvidencePauseMs());
            }
            ObjectNode row = verifyOne(page, productCodes.get(i), loc, runId, runStepId, step,
                    sapOfferFor(sapOffers, productCodes.get(i)));
            evidence.add(row);
            lines.add(formatRow(row));
            if (row.hasNonNull("failReason")) {
                failure = new RuntimeException(row.path("failReason").asText());
                break;
            }
        }
        String jsonPath = writeEvidence(runId, runStepId, evidence);
        String summary = String.join("\n", lines);
        if (StringUtils.hasText(jsonPath)) {
            summary = summary + "\nevidenceJson=" + jsonPath;
        }
        if (failure != null) {
            throw new RuntimeException(summary + "\n" + failure.getMessage(), failure);
        }
        return summary;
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
        return null;
    }

    private ObjectNode verifyOne(Page page, String productCode, String locale,
                                 String runId, String runStepId, RunStep step,
                                 BcrsSapOffer sap) {
        ObjectNode row = objectMapper.createObjectNode();
        row.put("productCode", productCode);
        row.put("locale", locale);
        if (sap != null) {
            row.put("sapEligibleForBcrs", sap.isEligibleForBcrs());
            if (sap.getBcrsDepositAmount() != null) {
                row.put("sapBcrsDepositAmount", sap.getBcrsDepositAmount());
                row.put("expectedAmount", BcrsPdpInventory.formattedAmount(sap.getBcrsDepositAmount()));
            }
            if (sap.getTotalBcrsContainers() != null) {
                row.put("sapTotalBcrsContainers", sap.getTotalBcrsContainers());
            }
            if (StringUtils.hasText(sap.getOfferId())) {
                row.put("sapOfferId", sap.getOfferId());
            }
        }
        CopyOnWriteArrayList<JsonNode> bodies = new CopyOnWriteArrayList<>();
        CopyOnWriteArrayList<String> urls = new CopyOnWriteArrayList<>();
        Consumer<Response> listener = response -> captureInventory(page, response, bodies, urls);
        page.onResponse(listener);
        try {
            try {
                storefrontActions.searchAndOpenPdp(page, productCode);
            } catch (RuntimeException ex) {
                row.put("openError", ex.getMessage());
                row.put("pageUrl", page.url());
                capturePdpScreenshot(page, productCode, runId, runStepId, step, row);
                row.put("failReason", "Could not open PDP for " + productCode + ": " + ex.getMessage());
                return row;
            }
            try {
                page.waitForCondition(
                        () -> BcrsPdpInventory.eligibleForBcrs(bestInventory(bodies))
                                || (!bodies.isEmpty() && BcrsPdpInventory.depositValue(bestInventory(bodies), locale) != null),
                        new Page.WaitForConditionOptions().setTimeout(20_000));
            } catch (RuntimeException ignored) {
                // inventory.json capture may have dropped the body; UI vs SAP still runs
            }
        } finally {
            page.offResponse(listener);
        }

        JsonNode inventory = bestInventory(bodies);
        boolean inventoryFlag = BcrsPdpInventory.eligibleForBcrs(inventory);
        Double inventoryAmount = BcrsPdpInventory.depositValue(inventory, locale);
        row.put("inventoryEligibleForBcrs", inventoryFlag);
        if (inventoryAmount != null) {
            row.put("inventoryDepositValue", inventoryAmount);
        }
        ArrayNode urlNode = row.putArray("inventoryJsonUrls");
        for (String url : urls) {
            urlNode.add(url);
        }

        try {
            storefrontActions.waitForPdpReady(page, productCode);
        } catch (RuntimeException ex) {
            row.put("pdpReadyError", ex.getMessage());
        }
        page.waitForTimeout(Math.max(2_000, uatProperties.getPlaywrightEvidencePauseMs()));
        String depositText = "";
        try {
            depositText = storefrontActions.bcrsDepositRowText(page);
        } catch (Exception ex) {
            depositText = "";
        }
        row.put("depositLineText", depositText);
        boolean uiMatchesSap = BcrsPdpInventory.uiMatchesSap(depositText, sap);
        row.put("uiMatchesSap", uiMatchesSap);
        if (inventoryAmount != null) {
            row.put("amountMatchesInventory", BcrsPdpInventory.depositLineMatches(depositText, inventoryAmount));
        }
        row.put("pageUrl", page.url());

        page.waitForTimeout(uatProperties.getPlaywrightEvidencePauseMs());
        capturePdpScreenshot(page, productCode, runId, runStepId, step, row);

        if (sap == null) {
            row.put("failReason", "No SAP DB BCRS Offer values for " + productCode
                    + ". Run RESOLVE_BCRS_PLP_PRODUCTS via HAC.");
        } else if (!sap.isEligibleForBcrs()) {
            row.put("failReason", "SAP DB eligibleForBcrs was not true for " + productCode
                    + " offer=" + sap.getOfferId());
        } else if (sap.getBcrsDepositAmount() == null) {
            row.put("failReason", "SAP DB had no bcrsDepositAmount for " + productCode);
        } else if (!StringUtils.hasText(depositText)
                || !depositText.toLowerCase(Locale.ROOT).contains("bcrs")) {
            row.put("failReason", "PDP UI did not show a BCRS Deposit line. ui=" + depositText);
        } else if (!uiMatchesSap) {
            row.put("failReason", "PDP UI BCRS amount did not match SAP DB. sap="
                    + BcrsPdpInventory.formattedAmount(sap.getBcrsDepositAmount())
                    + (sap.getTotalBcrsContainers() != null ? " containers=" + sap.getTotalBcrsContainers() : "")
                    + " ui=" + depositText);
        } else {
            row.put("bcrsPdp", true);
            row.put("eligibleForBcrs", true);
        }
        return row;
    }

    private void capturePdpScreenshot(Page page, String productCode, String runId, String runStepId,
                                      RunStep step, ObjectNode row) {
        String screenshot = screenshotUtil.captureNamed(page, runId, runStepId + "-pdp-" + productCode, false);
        if (StringUtils.hasText(screenshot)) {
            row.put("screenshotPath", screenshot);
            if (step != null) {
                step.setScreenshotPath(screenshot);
            }
        }
    }

    private JsonNode bestInventory(List<JsonNode> bodies) {
        JsonNode fallback = null;
        for (JsonNode body : bodies) {
            if (BcrsPdpInventory.eligibleForBcrs(body)) {
                return body;
            }
            if (fallback == null) {
                fallback = body;
            }
        }
        return fallback;
    }

    private void captureInventory(Page page, Response response,
                                  CopyOnWriteArrayList<JsonNode> bodies,
                                  CopyOnWriteArrayList<String> urls) {
        if (response.status() != 200 || !BcrsPdpInventory.isInventoryUrl(response.url())) {
            return;
        }
        urls.add(response.url());
        String body;
        try {
            body = response.text();
        } catch (Exception ignored) {
            try {
                body = page.request().get(response.url()).text();
            } catch (Exception ignoredAgain) {
                return;
            }
        }
        if (!StringUtils.hasText(body)) {
            return;
        }
        String trimmed = body.trim();
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            return;
        }
        try {
            bodies.add(objectMapper.readTree(trimmed));
        } catch (Exception ignored) {
            // skip non-JSON inventory siblings
        }
    }

    private String formatRow(ObjectNode row) {
        String line = row.path("productCode").asText()
                + " locale=" + row.path("locale").asText()
                + " sapEligible=" + row.path("sapEligibleForBcrs").asBoolean()
                + " sapAmount=" + row.path("sapBcrsDepositAmount").asText("")
                + " ui=" + row.path("depositLineText").asText("")
                + " uiMatchesSap=" + row.path("uiMatchesSap").asBoolean()
                + (row.hasNonNull("screenshotPath") ? " screenshot=" + row.path("screenshotPath").asText() : "");
        if (row.hasNonNull("failReason")) {
            line = line + " FAIL=" + row.path("failReason").asText();
        }
        return line;
    }

    private String writeEvidence(String runId, String runStepId, ArrayNode evidence) {
        if (!StringUtils.hasText(runId) || !StringUtils.hasText(runStepId)) {
            return "";
        }
        String relative = "artifacts/logs/" + runId + "/" + runStepId + "-bcrs-pdp.json";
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
