package com.automationhub.commerce.rewards.atlas;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Storefront-shaped CR / SkyTrax from Atlas JSON — same field mapping as Hybris
 * populateMemberDetails / populateCardEnquiryData / getSkyTraxVoucherDetails,
 * without using Hybris classes.
 */
@Component
public class AtlasRewardsMapper {

    public static final String REWARD_MEMBER_TYPE = "ChangiRewards";
    public static final int MIN_REDEEMABLE = 1000;
    public static final int POINTS_PER_DOLLAR = 200;
    public static final int CARD_NO_LENGTH = 19;

    private static final DateTimeFormatter ATLAS_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final DateTimeFormatter ATLAS_DAY = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final DateTimeFormatter UI_DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    public boolean atlasOk(JsonNode body) {
        if (body == null || body.isMissingNode()) {
            return false;
        }
        JsonNode status = body.get("return_status");
        int code = status == null || status.isNull() ? -1 : status.isNumber() ? status.asInt() : parseStatus(status.asText());
        String message = body.path("return_message").asText("");
        return code == 1 && (message.isBlank() || "Success".equalsIgnoreCase(message));
    }

    private static int parseStatus(String raw) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (Exception ignored) {
            return -1;
        }
    }

    public String changiRewardsCardNo(JsonNode memberEnquiry) {
        JsonNode chosen = pickCard(cardsOf(memberEnquiry.path("data").path("card_lists")));
        return chosen == null ? "" : trimCard(chosen.path("card_no").asText(""));
    }

    public Map<String, Object> crFromMemberEnquiry(JsonNode body) {
        return crFromCardNode(pickCard(cardsOf(body.path("data").path("card_lists"))));
    }

    public Map<String, Object> crFromCardEnquiry(JsonNode body) {
        JsonNode info = body.path("data").path("card_info");
        if (info.isMissingNode() || info.isNull() || info.isEmpty()) {
            info = pickCard(cardsOf(body.path("data").path("card_lists")));
        }
        return crFromCardNode(info);
    }

    /** Atlas sometimes sends card_lists as an array, a single object, or { card: [...] }. */
    static List<JsonNode> cardsOf(JsonNode lists) {
        List<JsonNode> cards = new ArrayList<>();
        if (lists == null || lists.isMissingNode() || lists.isNull()) {
            return cards;
        }
        if (lists.isArray()) {
            lists.forEach(cards::add);
            return cards;
        }
        if (lists.isObject()) {
            if (lists.has("card_no") || lists.has("tier_code") || lists.has("membership_type_code")) {
                cards.add(lists);
                return cards;
            }
            lists.fields().forEachRemaining(entry -> {
                if (entry.getValue().isArray()) {
                    entry.getValue().forEach(cards::add);
                } else if (entry.getValue().isObject() && entry.getValue().has("card_no")) {
                    cards.add(entry.getValue());
                }
            });
        }
        return cards;
    }

    static JsonNode pickCard(List<JsonNode> cards) {
        for (JsonNode card : cards) {
            if (REWARD_MEMBER_TYPE.equalsIgnoreCase(card.path("membership_type_code").asText())) {
                return card;
            }
        }
        return cards.isEmpty() ? null : cards.get(0);
    }

    public Map<String, Object> crFromCardNode(JsonNode card) {
        Map<String, Object> cr = new LinkedHashMap<>();
        if (card == null || card.isMissingNode() || card.isNull()) {
            return cr;
        }
        String tier = card.path("tier_code").asText("").toUpperCase(Locale.ROOT);
        double totalPoints = num(card, "total_points_bal", "points_bal");
        Double holding = optionalNum(card, "holding_points");
        Double atlasRedeemable = optionalNum(card, "redeemable_points");
        double applicable = atlasRedeemable != null
                ? atlasRedeemable
                : totalPoints - (holding == null ? 0 : holding);
        double redeemable = redeemablePoints(applicable);
        cr.put("source", "atlas");
        cr.put("cardNumber", trimCard(card.path("card_no").asText("")));
        cr.put("memberId", card.path("member_id").asText(""));
        cr.put("membershipTypeCode", card.path("membership_type_code").asText(""));
        cr.put("currentTier", tier);
        cr.put("nextTier", tier);
        cr.put("rewardPoints", totalPoints);
        cr.put("holdingPoints", holding);
        cr.put("redeemablePoints", redeemable);
        cr.put("totalRedeemablePoints", applicable);
        cr.put("balanceAmount", balanceAmount(applicable));
        cr.put("displayNettSpend", optionalNum(card, "current_tier_nett"));
        JsonNode current = cycle(card, "Current");
        JsonNode grace = cycle(card, "Grace");
        if (current != null) {
            LocalDate end = parseDate(current.path("cyc_end_date").asText(null));
            LocalDate expiry = parseDate(current.path("points_expiring_date").asText(null));
            cr.put("cycleEndDate", dateString(end));
            cr.put("cycleStartDate", dateString(cycleStart(end)));
            cr.put("expiryDate", dateString(expiry != null ? expiry : end));
        }
        if (grace != null) {
            cr.put("graceRewardPoints", optionalNum(grace, "points_bal_value"));
            cr.put("graceExpiryDate", dateString(parseDate(grace.path("points_expiring_date").asText(null))));
        }
        return cr;
    }

    public Map<String, Object> skyTraxFromSummary(JsonNode body) {
        Map<String, Object> sky = new LinkedHashMap<>();
        if (body == null) {
            return sky;
        }
        JsonNode vouchers = body.path("data").path("active_voucher_lists");
        List<JsonNode> rows = new ArrayList<>();
        if (vouchers.isArray()) {
            vouchers.forEach(rows::add);
        }
        Map<String, List<JsonNode>> grouped = new LinkedHashMap<>();
        for (JsonNode row : rows) {
            String key = row.path("voucher_type_code").asText("")
                    + "-" + row.path("valid_from").asText("")
                    + "-" + row.path("valid_to").asText("");
            grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(row);
        }
        List<List<JsonNode>> groups = new ArrayList<>(grouped.values());
        groups.sort(Comparator
                .comparing((List<JsonNode> group) -> parseDate(group.get(0).path("valid_to").asText(null)),
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(group -> num(group.get(0), "type_value"), Comparator.nullsLast(Double::compareTo))
                .thenComparingInt(List::size));
        List<Map<String, Object>> items = new ArrayList<>();
        int count = 0;
        double wallet = 0;
        for (List<JsonNode> group : groups) {
            if (group.isEmpty()) {
                continue;
            }
            JsonNode first = group.get(0);
            double value = group.stream().mapToDouble(item -> num(item, "type_value")).sum();
            int qty = group.size();
            count += qty;
            wallet += value;
            LocalDate expiry = parseDate(first.path("valid_to").asText(null));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", first.path("voucher_type_code").asText(""));
            item.put("name", first.path("voucher_type_name").asText(""));
            item.put("description", first.path("voucher_type_description").asText(""));
            item.put("imageLink", first.path("voucher_url").asText(""));
            item.put("count", qty);
            item.put("numberOfVoucher", qty);
            item.put("amount", round2(value));
            item.put("voucherValue", round2(value));
            item.put("expiryDate", expiry == null ? "" : UI_DAY.format(expiry));
            items.add(item);
        }
        sky.put("source", "atlas");
        sky.put("totalVoucherCount", count);
        sky.put("totalVoucherValue", round2(wallet));
        sky.put("vouchers", items);
        sky.put("vouchersList", items);
        return sky;
    }

    public static double redeemablePoints(double points) {
        if (points < MIN_REDEEMABLE || POINTS_PER_DOLLAR <= 0) {
            return 0;
        }
        return points - (points % POINTS_PER_DOLLAR);
    }

    public static double balanceAmount(double points) {
        if (points < MIN_REDEEMABLE || POINTS_PER_DOLLAR <= 0) {
            return 0;
        }
        return (int) (points / POINTS_PER_DOLLAR);
    }

    static String trimCard(String card) {
        if (!StringUtils.hasText(card)) {
            return "";
        }
        String value = card.trim();
        return value.length() > CARD_NO_LENGTH ? value.substring(0, CARD_NO_LENGTH) : value;
    }

    private static JsonNode cycle(JsonNode card, String type) {
        JsonNode lists = card.path("reward_cycle_lists");
        if (!lists.isArray()) {
            return null;
        }
        for (JsonNode cycle : lists) {
            if (type.equalsIgnoreCase(cycle.path("points_type").asText())) {
                return cycle;
            }
        }
        return null;
    }

    private static LocalDate cycleStart(LocalDate cycleEnd) {
        if (cycleEnd == null) {
            return null;
        }
        return LocalDate.of(cycleEnd.getYear() - 1, 4, 1);
    }

    private static LocalDate parseDate(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String value = raw.trim();
        try {
            if (value.length() >= 19 && value.charAt(10) == 'T') {
                return LocalDate.parse(value.substring(0, 19), ATLAS_DATE);
            }
            if (value.length() >= 10) {
                return LocalDate.parse(value.substring(0, 10), ATLAS_DAY);
            }
        } catch (DateTimeParseException ignored) {
        }
        return null;
    }

    private static String dateString(LocalDate date) {
        if (date == null) {
            return "";
        }
        return Date.from(date.atStartOfDay(ZoneId.systemDefault()).toInstant()).toString();
    }

    private static double num(JsonNode node, String... keys) {
        Double value = optionalNum(node, keys);
        return value == null ? 0 : value;
    }

    private static Double optionalNum(JsonNode node, String... keys) {
        if (node == null) {
            return null;
        }
        for (String key : keys) {
            JsonNode value = node.get(key);
            if (value != null && value.isNumber()) {
                return value.asDouble();
            }
            if (value != null && value.isTextual() && StringUtils.hasText(value.asText())) {
                try {
                    return Double.parseDouble(value.asText().replace(",", ""));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return null;
    }

    private static double round2(double value) {
        return Math.round(value * 100d) / 100d;
    }
}
