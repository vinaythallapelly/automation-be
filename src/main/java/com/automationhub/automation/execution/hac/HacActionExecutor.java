package com.automationhub.automation.execution.hac;

import com.automationhub.commerce.bcrs.BcrsPlpProductParser;
import com.automationhub.commerce.bcrs.BcrsSapOffer;
import com.automationhub.commerce.bcrs.BcrsTestData;
import com.automationhub.commerce.bcrs.BcrsTestDataService;
import com.automationhub.config.UatCredentialResolver;
import com.automationhub.config.UatProperties;
import com.automationhub.automation.execution.ActionCodes;
import com.automationhub.automation.execution.ActionExecutionContext;
import com.automationhub.automation.execution.ActionExecutor;
import com.automationhub.automation.execution.StepRunner;
import com.automationhub.playwright.actions.hac.HacActions;
import com.microsoft.playwright.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
public class HacActionExecutor implements ActionExecutor {

    private static final String PAGE = "hac";
    private static final Pattern CODE_PATTERN = Pattern.compile("^([A-Za-z0-9._-]{4,})\\b");

    private final StepRunner stepRunner;
    private final HacActions hacActions;
    private final BcrsTestDataService testDataService;
    private final UatProperties uatProperties;
    private final UatCredentialResolver credentials;

    @Override
    public Set<String> actionCodes() {
        return Set.of(
                ActionCodes.RESOLVE_BCRS_SKUS,
                ActionCodes.RESOLVE_BCRS_PLP_PRODUCTS,
                ActionCodes.OPEN_HAC,
                ActionCodes.HAC_LOGIN,
                ActionCodes.FLEXIBLE_SEARCH,
                ActionCodes.SET_ENABLE_BCRS,
                ActionCodes.HAC_VERIFY_OFFER_BCRS,
                ActionCodes.HAC_VERIFY_NO_DUMMY_BCRS_SKU
        );
    }

    @Override
    public void execute(ActionExecutionContext context) {
        String code = context.getAction().getActionCode();
        if (ActionCodes.RESOLVE_BCRS_SKUS.equals(code) && testDataService.hasConfiguredSku("bcrsYes")) {
            seedFromJson(context);
            stepRunner.runApi(context, () -> "Loaded BCRS SKUs from bcrs-uat2.json");
            return;
        }
        stepRunner.runUi(context, PAGE, page -> dispatch(code, context, page));
    }

    private String dispatch(String code, ActionExecutionContext ctx, Page page) {
        return switch (code) {
            case ActionCodes.OPEN_HAC -> {
                hacActions.open(page);
                yield "Opened HAC " + page.url();
            }
            case ActionCodes.HAC_LOGIN -> {
                hacActions.login(page, credentials.hacUser(ctx.getRun()), credentials.hacPassword(ctx.getRun()));
                yield "HAC login succeeded";
            }
            case ActionCodes.FLEXIBLE_SEARCH -> hacActions.flexibleSearch(page, requiredQuery(ctx));
            case ActionCodes.SET_ENABLE_BCRS -> setEnableBcrs(ctx, page);
            case ActionCodes.HAC_VERIFY_OFFER_BCRS -> verifyOffer(ctx, page);
            case ActionCodes.HAC_VERIFY_NO_DUMMY_BCRS_SKU -> verifyNoDummySku(page);
            case ActionCodes.RESOLVE_BCRS_SKUS -> resolveFromHac(ctx, page);
            case ActionCodes.RESOLVE_BCRS_PLP_PRODUCTS -> resolvePlpBaseProducts(ctx, page);
            default -> throw new IllegalArgumentException("Unsupported HAC action: " + code);
        };
    }

    private String setEnableBcrs(ActionExecutionContext ctx, Page page) {
        boolean enabled = ctx.boolParam("enableBcrs", true);
        String uid = uatProperties.getBaseStoreUid();
        String impex = "UPDATE BaseStore;uid[unique=true];enableBcrs\n;" + uid + ";" + enabled;
        String result = hacActions.importImpex(page, impex);
        ctx.putRuntime("enableBcrs", enabled);
        return "Set BaseStore.enableBcrs=" + enabled + " for " + uid + "\n" + result;
    }

    private String verifyOffer(ActionExecutionContext ctx, Page page) {
        String sku = testDataService.resolveSkuCode(ctx);
        if (!StringUtils.hasText(sku)) {
            throw new RuntimeException("provision TREX-synced BCRS offer: no SKU to inspect in HAC.");
        }
        boolean expectEligible = ctx.boolParam("eligibleForBcrs", true);
        String query = "SELECT {o.id}, {o.eligibleForBcrs}, {o.bcrsDepositAmount}, {o.totalBcrsContainers} "
                + "FROM {Offer AS o} WHERE {o.id} = '" + sku + "'";
        String result = hacActions.flexibleSearch(page, query);
        if (expectEligible && !result.toLowerCase().contains("true") && !result.contains("1")) {
            throw new RuntimeException("Offer " + sku + " was not BCRS-eligible in HAC. Result:\n" + result);
        }
        if (!expectEligible && result.toLowerCase().contains("true")) {
            throw new RuntimeException("Offer " + sku + " unexpectedly BCRS-eligible. Result:\n" + result);
        }
        return result;
    }

    private String verifyNoDummySku(Page page) {
        String result = hacActions.flexibleSearch(page, testDataService.query("dummyBcrsSkus"));
        if (result.contains("BCRS-") && result.lines().count() > 2) {
            throw new RuntimeException("Dummy BCRS SKU rows found; catalog should update the sellable Offer only.\n" + result);
        }
        return "No dummy BCRS-* SKU rows found. " + result;
    }

    private String resolveFromHac(ActionExecutionContext ctx, Page page) {
        hacActions.open(page);
        hacActions.login(page, credentials.hacUser(ctx.getRun()), credentials.hacPassword(ctx.getRun()));
        String yes = hacActions.flexibleSearch(page, testDataService.query("bcrsYesOffers"));
        String code = firstCode(yes);
        if (!StringUtils.hasText(code)) {
            throw new RuntimeException("provision TREX-synced BCRS offer: Flexible Search returned no eligibleForBcrs=true Offers.\n" + yes);
        }
        testDataService.rememberSku(ctx, "bcrsYes", code, testDataService.data().getDepositPerContainer(), 1);
        BcrsTestData.Sku six = testDataService.sku("bcrsSixPack");
        if (six != null && StringUtils.hasText(six.getCode())) {
            testDataService.rememberSku(ctx, "bcrsSixPack", six.getCode(), six.getBcrsDepositAmount(), six.getTotalBcrsContainers());
        } else {
            testDataService.rememberSku(ctx, "bcrsSixPack", code, testDataService.data().getSixPackDeposit(), 6);
        }
        try {
            String no = hacActions.flexibleSearch(page, testDataService.query("bcrsNoOffers"));
            String noCode = firstCode(no);
            if (StringUtils.hasText(noCode)) {
                testDataService.rememberSku(ctx, "bcrsNo", noCode, 0d, 0);
            }
        } catch (Exception ex) {
            ctx.putRuntime("bcrsNo.resolveWarning", ex.getMessage());
        }
        return "Resolved BCRS Yes SKU=" + code + " from HAC Flexible Search";
    }

    private String resolvePlpBaseProducts(ActionExecutionContext ctx, Page page) {
        hacActions.open(page);
        hacActions.login(page, credentials.hacUser(ctx.getRun()), credentials.hacPassword(ctx.getRun()));
        List<String> filter = uiMpNumbers(ctx);
        int limit = filter.isEmpty()
                ? BcrsPlpProductParser.clampCount(ctx.intParam("bcrsProductCount", 1))
                : filter.size();
        String script = loadPlpGroovyScript(limit, filter);
        String result = hacActions.executeGroovy(page, script);
        List<BcrsSapOffer> sap = BcrsPlpProductParser.parseSapOffers(result, Math.max(limit, 25));
        List<String> codes = sap.isEmpty()
                ? BcrsPlpProductParser.parseMpCodes(result, limit)
                : sap.stream().map(BcrsSapOffer::getProductCode).toList();
        if (!filter.isEmpty()) {
            List<BcrsSapOffer> matched = new java.util.ArrayList<>();
            List<String> ordered = new java.util.ArrayList<>();
            for (String mp : filter) {
                BcrsSapOffer found = sap.stream()
                        .filter(offer -> mp.equalsIgnoreCase(offer.getProductCode()))
                        .findFirst()
                        .orElse(null);
                if (found == null) {
                    throw new RuntimeException("SAP DB had no BCRS Offer for MP " + mp + ". Result:\n" + result);
                }
                matched.add(found);
                ordered.add(found.getProductCode());
            }
            sap = matched;
            codes = ordered;
        }
        if (codes.isEmpty()) {
            throw new RuntimeException("HAC groovy returned no BCRS base product codes (MP numbers). Result:\n" + result);
        }
        testDataService.rememberPlpProducts(ctx, codes);
        testDataService.rememberSapOffers(ctx, sap);
        String amounts = sap.stream()
                .map(offer -> offer.getProductCode()
                        + " eligible=" + offer.isEligibleForBcrs()
                        + " amount=" + offer.getBcrsDepositAmount()
                        + " containers=" + offer.getTotalBcrsContainers())
                .reduce((a, b) -> a + "; " + b)
                .orElse(String.join(", ", codes));
        return "Resolved " + codes.size() + " BCRS MP(s) from SAP DB: " + amounts;
    }

    private List<String> uiMpNumbers(ActionExecutionContext ctx) {
        String fromRun = ctx.getRun() != null ? ctx.getRun().getBcrsMpNumbers() : null;
        List<String> codes = BcrsPlpProductParser.parseUserMpInput(fromRun, 25);
        if (!codes.isEmpty()) {
            return codes;
        }
        return BcrsPlpProductParser.parseUserMpInput(ctx.param("bcrsMpNumbers"), 25);
    }

    private String loadPlpGroovyScript(int limit, List<String> filter) {
        ClassPathResource resource = new ClassPathResource("bcrs/resolve-bcrs-base-products.groovy");
        try (var in = resource.getInputStream()) {
            String template = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            String mps = "";
            if (filter != null && !filter.isEmpty()) {
                List<String> clean = new java.util.ArrayList<>();
                for (String mp : filter) {
                    String token = mp.replaceAll("[^A-Za-z0-9._-]", "");
                    if (!token.isEmpty()) {
                        clean.add(token);
                    }
                }
                mps = String.join(",", clean);
            }
            return template
                    .replace("__LIMIT__", String.valueOf(limit))
                    .replace("__FILTER_MPS__", mps);
        } catch (Exception ex) {
            throw new RuntimeException("Could not load BCRS PLP groovy script", ex);
        }
    }

    private void seedFromJson(ActionExecutionContext ctx) {
        testDataService.data().getSkus().forEach((key, sku) -> {
            String code = StringUtils.hasText(sku.getCode()) ? sku.getCode() : sku.getProductCode();
            if (StringUtils.hasText(code)) {
                testDataService.rememberSku(ctx, key, code, sku.getBcrsDepositAmount(), sku.getTotalBcrsContainers());
            }
        });
    }

    private String requiredQuery(ActionExecutionContext ctx) {
        String query = ctx.param("query");
        if (!StringUtils.hasText(query)) {
            String queryKey = ctx.param("queryKey", "bcrsYesOffers");
            query = testDataService.query(queryKey);
        }
        if (!StringUtils.hasText(query)) {
            throw new RuntimeException("FLEXIBLE_SEARCH requires query or queryKey");
        }
        return query;
    }

    private String firstCode(String result) {
        if (!StringUtils.hasText(result)) {
            return null;
        }
        for (String raw : result.split("\\R")) {
            String line = raw.trim();
            if (line.isBlank()
                    || line.toLowerCase().startsWith("code")
                    || line.contains("---")
                    || line.equalsIgnoreCase("true")
                    || line.equalsIgnoreCase("false")) {
                continue;
            }
            Matcher matcher = CODE_PATTERN.matcher(line);
            if (matcher.find()) {
                return matcher.group(1);
            }
        }
        return null;
    }
}
