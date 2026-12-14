package com.automationhub.commerce.bcrs;

import com.automationhub.automation.execution.ActionExecutionContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

@Service
public class BcrsTestDataService {

    private final BcrsTestData data;

    public BcrsTestDataService(ObjectMapper objectMapper) throws Exception {
        ClassPathResource resource = new ClassPathResource("bcrs/bcrs-uat2.json");
        try (InputStream in = resource.getInputStream()) {
            this.data = objectMapper.readValue(in, BcrsTestData.class);
        }
    }

    public BcrsTestData data() {
        return data;
    }

    public BcrsTestData.Sku sku(String key) {
        return data.getSkus().get(key);
    }

    /**
     * Resolve a SKU code from step params (sku / skuKey) or runtime, then test-data JSON.
     */
    public String resolveSkuCode(ActionExecutionContext ctx) {
        String direct = ctx.param("sku");
        if (StringUtils.hasText(direct)) {
            return direct;
        }
        String key = ctx.param("skuKey", "bcrsYes");
        Object runtime = ctx.runtimeValue("sku." + key);
        if (runtime != null && StringUtils.hasText(String.valueOf(runtime))) {
            return String.valueOf(runtime);
        }
        BcrsTestData.Sku configured = sku(key);
        if (configured != null && StringUtils.hasText(configured.getCode())) {
            return configured.getCode();
        }
        if (configured != null && StringUtils.hasText(configured.getProductCode())) {
            return configured.getProductCode();
        }
        return null;
    }

    public BcrsTestData.Sku resolveSku(ActionExecutionContext ctx) {
        String key = ctx.param("skuKey", "bcrsYes");
        BcrsTestData.Sku configured = sku(key);
        return configured != null ? configured : new BcrsTestData.Sku();
    }

    public String query(String key) {
        return data.getQueries().get(key);
    }

    public void rememberSku(ActionExecutionContext ctx, String key, String code, Double deposit, Integer containers) {
        if (StringUtils.hasText(code)) {
            ctx.putRuntime("sku." + key, code);
        }
        if (deposit != null) {
            ctx.putRuntime("deposit." + key, deposit);
        }
        if (containers != null) {
            ctx.putRuntime("containers." + key, containers);
        }
    }

    public void rememberPlpProducts(ActionExecutionContext ctx, List<String> codes) {
        List<String> copy = new ArrayList<>(codes);
        ctx.putRuntime("bcrsPlpProductCodes", copy);
        if (!copy.isEmpty()) {
            rememberSku(ctx, "bcrsYes", copy.get(0), data.getDepositPerContainer(), 1);
        }
    }

    public void rememberSapOffers(ActionExecutionContext ctx, List<BcrsSapOffer> offers) {
        ctx.putRuntime("bcrsSapOffers", new ArrayList<>(offers));
        if (!offers.isEmpty()) {
            BcrsSapOffer first = offers.get(0);
            rememberSku(ctx, "bcrsYes", first.getProductCode(), first.getBcrsDepositAmount(),
                    first.getTotalBcrsContainers());
        }
    }

    @SuppressWarnings("unchecked")
    public List<BcrsSapOffer> sapOffers(ActionExecutionContext ctx) {
        Object runtime = ctx.runtimeValue("bcrsSapOffers");
        if (!(runtime instanceof List<?> list) || list.isEmpty()) {
            return List.of();
        }
        List<BcrsSapOffer> offers = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof BcrsSapOffer offer) {
                offers.add(offer);
            }
        }
        return offers;
    }

    public BcrsTestData.Checkout checkout() {
        return data.getCheckout() != null ? data.getCheckout() : new BcrsTestData.Checkout();
    }

    public BcrsSapOffer sapOffer(ActionExecutionContext ctx, String productCode) {
        if (!StringUtils.hasText(productCode)) {
            return null;
        }
        for (BcrsSapOffer offer : sapOffers(ctx)) {
            if (productCode.equalsIgnoreCase(offer.getProductCode())) {
                return offer;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    public List<String> plpProductCodes(ActionExecutionContext ctx) {
        Object runtime = ctx.runtimeValue("bcrsPlpProductCodes");
        if (runtime instanceof List<?> list && !list.isEmpty()) {
            List<String> codes = new ArrayList<>();
            for (Object item : list) {
                if (item != null && StringUtils.hasText(String.valueOf(item))) {
                    codes.add(String.valueOf(item));
                }
            }
            return codes;
        }
        String sku = resolveSkuCode(ctx);
        if (StringUtils.hasText(sku)) {
            return List.of(sku);
        }
        return List.of();
    }

    public boolean hasConfiguredSku(String key) {
        BcrsTestData.Sku sku = sku(key);
        return sku != null && (StringUtils.hasText(sku.getCode()) || StringUtils.hasText(sku.getProductCode()));
    }
}
