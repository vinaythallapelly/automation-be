package com.automationhub.playwright.actions.storefront;

import com.automationhub.commerce.bcrs.BcrsPlpProductParser;
import com.automationhub.commerce.bcrs.BcrsPlpSearchJson;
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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

@Component
@RequiredArgsConstructor
public class BcrsPlpStorefrontVerifier {

    private final StorefrontActions storefrontActions;
    private final ObjectMapper objectMapper;
    private final ScreenshotUtil screenshotUtil;
    private final UatProperties uatProperties;

    public String verifyProducts(Page page, java.util.List<String> productCodes, String locale,
                                 String runId, String runStepId, RunStep step) {
        if (productCodes == null || productCodes.isEmpty()) {
            throw new RuntimeException("No BCRS base product MP numbers to search. Run RESOLVE_BCRS_PLP_PRODUCTS first.");
        }
        ArrayNode evidence = objectMapper.createArrayNode();
        List<String> lines = new ArrayList<>();
        RuntimeException failure = null;
        for (int i = 0; i < productCodes.size(); i++) {
            if (i > 0) {
                storefrontActions.openFirstProductToClearSearch(page);
                page.waitForTimeout(uatProperties.getPlaywrightEvidencePauseMs());
            }
            ObjectNode row = verifyOne(page, productCodes.get(i), runId, runStepId, step);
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

    private ObjectNode verifyOne(Page page, String productCode, String runId, String runStepId, RunStep step) {
        ObjectNode row = objectMapper.createObjectNode();
        row.put("productCode", productCode);
        CapturedSearches captured;
        try {
            captured = searchFromBoxAndCaptureJson(page, productCode);
        } catch (RuntimeException ex) {
            row.put("failReason", ex.getMessage());
            captureLoadedPlp(page, productCode, runId, runStepId, step, row, false);
            return row;
        }
        JsonNode searchJson = captured.best;
        boolean present = BcrsPlpProductParser.productPresent(searchJson, productCode);
        boolean flag = BcrsPlpProductParser.eligibleFlagForProduct(searchJson, productCode);
        row.put("presentInSearchJson", present);
        row.put("eligibleForBcrs", flag);
        JsonNode product = BcrsPlpProductParser.productNode(searchJson, productCode);
        if (product != null) {
            row.set("product", product);
        }
        ArrayNode urls = row.putArray("searchJsonUrls");
        for (String url : captured.urls) {
            urls.add(url);
        }

        boolean logo = captureLoadedPlp(page, productCode, runId, runStepId, step, row, true);
        if (!present) {
            row.put("failReason", "Search did not return product " + productCode + " on " + page.url()
                    + " captured=" + captured.urls);
        } else if (!flag) {
            row.put("failReason", "Search JSON eligibleForBcrs was not true for " + productCode
                    + " captured=" + captured.urls);
        } else if (!logo) {
            row.put("failReason", "BCRS logo (img alt=bcrs-icon) was not on the product card for " + productCode
                    + ". Sidebar text like 'BCRS DEV STORE' is ignored. url=" + page.url());
        } else {
            row.put("bcrsProduct", true);
        }
        return row;
    }

    private boolean captureLoadedPlp(Page page, String productCode, String runId, String runStepId,
                                     RunStep step, ObjectNode row, boolean waitForCards) {
        if (waitForCards) {
            try {
                storefrontActions.waitForPlpResults(page);
            } catch (Exception ignored) {
                // still screenshot whatever loaded
            }
        }
        boolean logo = storefrontActions.waitForBcrsLogo(page, waitForCards ? 10_000 : 2_000);
        row.put("logoAltBcrsIcon", logo);
        row.put("pageUrl", page.url());
        page.waitForTimeout(Math.max(2_000, uatProperties.getPlaywrightEvidencePauseMs()));
        String screenshot = screenshotUtil.captureNamed(page, runId, runStepId + "-" + productCode, false);
        if (StringUtils.hasText(screenshot)) {
            row.put("screenshotPath", screenshot);
            if (step != null) {
                step.setScreenshotPath(screenshot);
            }
        }
        return logo;
    }

    private String formatRow(ObjectNode row) {
        String line = row.path("productCode").asText()
                + " presentInSearchJson=" + row.path("presentInSearchJson").asBoolean()
                + " eligibleForBcrs=" + row.path("eligibleForBcrs").asBoolean()
                + " logo=bcrs-icon=" + row.path("logoAltBcrsIcon").asBoolean()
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
        String relative = "artifacts/logs/" + runId + "/" + runStepId + "-bcrs-plp.json";
        try {
            Path dest = Paths.get(relative);
            Files.createDirectories(dest.getParent());
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(dest.toFile(), evidence);
            return relative;
        } catch (Exception ex) {
            return "";
        }
    }

    private CapturedSearches searchFromBoxAndCaptureJson(Page page, String productCode) {
        CopyOnWriteArrayList<JsonNode> bodies = new CopyOnWriteArrayList<>();
        CopyOnWriteArrayList<String> urls = new CopyOnWriteArrayList<>();
        Consumer<Response> listener = response -> captureIfProductSearch(page, response, productCode, bodies, urls);
        page.onResponse(listener);
        try {
            storefrontActions.typeProductCodeInSearchBox(page, productCode);
            page.waitForCondition(
                    () -> BcrsPlpProductParser.eligibleFlagForProduct(
                            BcrsPlpSearchJson.pickBest(List.copyOf(bodies), productCode), productCode),
                    new Page.WaitForConditionOptions().setTimeout(25_000));
        } catch (RuntimeException first) {
            JsonNode best = BcrsPlpSearchJson.pickBest(List.copyOf(bodies), productCode);
            if (best != null) {
                return new CapturedSearches(best, List.copyOf(urls));
            }
            throw new RuntimeException("Could not capture product search.json for " + productCode
                    + " captured=" + urls + ": " + first.getMessage(), first);
        } catch (Exception ex) {
            throw new RuntimeException("Could not capture product search.json for " + productCode
                    + " captured=" + urls + ": " + ex.getMessage(), ex);
        } finally {
            page.offResponse(listener);
        }
        return new CapturedSearches(BcrsPlpSearchJson.pickBest(List.copyOf(bodies), productCode), List.copyOf(urls));
    }

    private void captureIfProductSearch(Page page, Response response, String productCode,
                                        CopyOnWriteArrayList<JsonNode> bodies,
                                        CopyOnWriteArrayList<String> urls) {
        if (response.status() != 200 || !BcrsPlpSearchJson.isProductResultsUrl(response.url(), productCode)) {
            return;
        }
        urls.add(response.url());
        String body = readBody(page, response);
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
            // skip non-product JSON siblings
        }
    }

    private String readBody(Page page, Response response) {
        try {
            return response.text();
        } catch (Exception ignored) {
            try {
                return page.request().get(response.url()).text();
            } catch (Exception ignoredAgain) {
                return "";
            }
        }
    }

    private record CapturedSearches(JsonNode best, List<String> urls) {
    }
}
