package com.automationhub.saputilities.promotions;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Group A promo labels (ISCCR-23521) mapped to existing PromotionSourceRuleTemplate codes.
 * Only templates listed here are offered in Create Promotion label mode.
 * See docs/GROUP-A-PROMO-LABELS.md.
 */
public final class CreatePromotionLabels {

    public record Entry(String templateCode, String label, int priority) {}

    /** Group A labels in ticket order (priority). */
    public static final List<String> LABEL_ORDER = List.of(
            "Buy X Get Y",
            "x% Off",
            "Buy X Get Y At S$X off",
            "Buy X Get Y At x% Off",
            "Buy X Get x% Off",
            "Buy X Get S$x Off",
            "Buy X for S$XX",
            "X% Off S$Y",
            "S$X Off S$Y",
            "Promo");

    private static final Map<String, Entry> BY_CODE = new LinkedHashMap<>();

    static {
        // Priority 3
        add("Bundle_B2FixedDiscount_ProdB_Template", "Buy X Get Y At S$X off", 3);
        // Priority 4
        add("Bundle_B2PercentageDiscount_ProdB_Template", "Buy X Get Y At x% Off", 4);
        // Priority 5a — Buy X Get x% Off
        add("PercentageDiscount_Prod_Template", "Buy X Get x% Off", 5);
        add("Bundle_B2PercentageDiscount_Prod_Template", "Buy X Get x% Off", 5);
        add("Bundle_B2PercentageDiscount_Brand_Template", "Buy X Get x% Off", 5);
        add("Bundle_B2PercentageDiscount_Store_Template", "Buy X Get x% Off", 5);
        // Priority 5b — Buy X Get S$x Off
        add("FixedDiscount_Prod_Template", "Buy X Get S$x Off", 5);
        add("Bundle_B2FixedDiscount_Prod_Template", "Buy X Get S$x Off", 5);
        add("Bundle_B2FixedDiscount_Brand_Template", "Buy X Get S$x Off", 5);
        add("Bundle_B2FixedDiscount_Store_Template", "Buy X Get S$x Off", 5);
        // Priority 5c — Buy X for S$XX
        add("MixedBundle_FixedPrice_Template", "Buy X for S$XX", 5);
        add("Bundle_B2FixedPrice_Prod_Template", "Buy X for S$XX", 5);
        add("Bundle_B2FixedPrice_Brand_Template", "Buy X for S$XX", 5);
        // Priority 6c — X% Off S$Y
        add("PercentageDiscount_Brand_Template", "X% Off S$Y", 6);
        add("PercentageDiscount_Brands_Template", "X% Off S$Y", 6);
        // Priority 6e — X% Off S$Y
        add("PercentageDiscount_Store_Template", "X% Off S$Y", 6);
        add("PercentageDiscount_StoreTier1_Template", "X% Off S$Y", 6);
        add("PercentageDiscount_StoreTier2_Template", "X% Off S$Y", 6);
        // Flagged: confirm with Seller Centre / business
        add("PercentageDiscount_wMinSpend_Template", "X% Off S$Y", 6);
        // Priority 6d — S$X Off S$Y
        add("FixedDiscount_Brand_Template", "S$X Off S$Y", 6);
        // Priority 6f — S$X Off S$Y
        add("FixedDiscount_Store_Template", "S$X Off S$Y", 6);
        add("FixedDiscount_StoreTier2_Template", "S$X Off S$Y", 6);
        add("FixedDiscount_wMinSpend_Template", "S$X Off S$Y", 6);
        // Priority 7 — Promo (anything not in 1–6)
        add("PercentageDiscount_forBundle_Template", "Promo", 7);
        // Flagged: GWP set-ups treated as Promo
        add("GWP_wMinSpend_Template", "Promo", 7);
        add("GWP_wPurchaseofQualifyingProd_Template", "Promo", 7);
        add("GWP_wPurchaseofQualifyingCategory_Template", "Promo", 7);
    }

    private CreatePromotionLabels() {}

    private static void add(String templateCode, String label, int priority) {
        BY_CODE.putIfAbsent(templateCode, new Entry(templateCode, label, priority));
    }

    public static Optional<Entry> find(String templateCode) {
        if (templateCode == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(BY_CODE.get(templateCode.trim()));
    }

    /** Template codes mapped by name (sent to HAC so it can validate Group A templates). */
    public static List<String> allCodes() {
        return List.copyOf(BY_CODE.keySet());
    }

    /**
     * Structural match from HAC (template without a known code):
     * "Buy X Get Y" = container condition + 100% partner percentage discount (ISCCR-23521 priority 1).
     */
    public static Optional<Entry> fromHint(String hint) {
        if ("Buy X Get Y".equals(hint)) {
            return Optional.of(new Entry("(structure) Buy X Get Y", "Buy X Get Y", 1));
        }
        return Optional.empty();
    }
}
