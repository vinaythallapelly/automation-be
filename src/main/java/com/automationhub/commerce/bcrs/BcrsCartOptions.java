package com.automationhub.commerce.bcrs;

import org.springframework.util.StringUtils;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

public final class BcrsCartOptions {

    public static final String ADD = "add";
    public static final String INCREASE = "increase";
    public static final String DECREASE = "decrease";
    public static final String REMOVE = "remove";
    public static final String PLACE = "place";

    public static final String HOME = "home";
    public static final String ARRIVAL = "arrival";
    public static final String DEPARTURE = "departure";

    private final Set<String> operations;
    private final int addQty;
    private final int increaseQty;
    private final int decreaseQty;
    private final String collection;

    private BcrsCartOptions(Set<String> operations, int addQty, int increaseQty, int decreaseQty, String collection) {
        this.operations = operations;
        this.addQty = addQty;
        this.increaseQty = increaseQty;
        this.decreaseQty = decreaseQty;
        this.collection = collection;
    }

    public static BcrsCartOptions parse(String operations, Integer addQty, Integer increaseQty,
                                        Integer decreaseQty, String collection, Boolean placeOrder) {
        Set<String> ops = parseOperations(operations, placeOrder);
        int add = clampQty(addQty, 1);
        int increase = clampQty(increaseQty, 3);
        int decrease = clampQty(decreaseQty, 1);
        if (ops.contains(DECREASE) && !ops.contains(INCREASE) && add <= decrease) {
            add = Math.min(25, decrease + 1);
        }
        if (ops.contains(INCREASE) && increase <= add) {
            increase = Math.min(25, add + 1);
        }
        if (ops.contains(DECREASE) && decrease >= increase && ops.contains(INCREASE)) {
            decrease = Math.max(1, increase - 1);
        }
        if (ops.contains(PLACE)) {
            ops.remove(REMOVE);
        }
        return new BcrsCartOptions(ops, add, increase, decrease, normalizeCollection(collection));
    }

    public static Set<String> parseOperations(String raw, Boolean placeOrder) {
        Set<String> ops = new LinkedHashSet<>();
        if (!StringUtils.hasText(raw)) {
            ops.add(ADD);
            ops.add(INCREASE);
            ops.add(DECREASE);
            if (!Boolean.FALSE.equals(placeOrder)) {
                ops.add(PLACE);
            }
            return ops;
        }
        for (String token : raw.toLowerCase(Locale.ROOT).split("[,;\\s]+")) {
            String op = token.trim();
            if (op.isEmpty()) {
                continue;
            }
            if ("update".equals(op)) {
                ops.add(INCREASE);
                ops.add(DECREASE);
                continue;
            }
            if (ADD.equals(op) || INCREASE.equals(op) || DECREASE.equals(op)
                    || REMOVE.equals(op) || PLACE.equals(op)) {
                ops.add(op);
            }
        }
        if (Boolean.TRUE.equals(placeOrder)) {
            ops.add(PLACE);
        }
        if (Boolean.FALSE.equals(placeOrder)) {
            ops.remove(PLACE);
        }
        if (ops.isEmpty()) {
            ops.add(ADD);
        }
        return ops;
    }

    public static String normalizeCollection(String raw) {
        if (!StringUtils.hasText(raw)) {
            return HOME;
        }
        String lower = raw.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
        if (lower.contains("arrival")) {
            return ARRIVAL;
        }
        if (lower.contains("departure")) {
            return DEPARTURE;
        }
        return HOME;
    }

    public static int clampQty(Integer requested, int fallback) {
        if (requested == null || requested < 1) {
            return fallback;
        }
        return Math.min(25, requested);
    }

    public boolean includeAdd() {
        return operations.contains(ADD);
    }

    public boolean includeIncrease() {
        return operations.contains(INCREASE);
    }

    public boolean includeDecrease() {
        return operations.contains(DECREASE);
    }

    public boolean includeRemove() {
        return operations.contains(REMOVE);
    }

    public boolean includePlace() {
        return operations.contains(PLACE);
    }

    public boolean needsFlight() {
        return includePlace();
    }

    public boolean needsHomeDelivery() {
        return includePlace() && HOME.equals(collection);
    }

    public String collection() {
        return collection;
    }

    public String collectionDataTestId() {
        return switch (collection) {
            case ARRIVAL -> "traveller:arrival";
            case DEPARTURE -> "traveller:departure";
            default -> "traveller:delivery";
        };
    }

    public int addQty() {
        return addQty;
    }

    public int increaseQty() {
        return increaseQty;
    }

    public int decreaseQty() {
        return decreaseQty;
    }

    public String summary() {
        return "ops=" + String.join(",", operations)
                + " collection=" + collection
                + " addQty=" + addQty
                + " increaseQty=" + increaseQty
                + " decreaseQty=" + decreaseQty;
    }
}
