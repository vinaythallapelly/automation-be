package com.automationhub.promotionapproval.browser;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;

import java.util.Locale;

/**
 * Visible Backoffice promotion editor toolbar for ISCCR-23944 Req 1.
 */
public record PromotionToolbarSnapshot(
        boolean submitForApproval,
        boolean approveAndPublish,
        boolean publish,
        boolean create,
        String rawText
) {

    public static PromotionToolbarSnapshot from(Page page) {
        String html = "";
        String text = page.locator("body").innerText();
        try {
            Locator chunks = page.locator(
                    ".yw-editorarea, .ye-editor-area, .ye-actionslot, .yw-editorarea-toolbar, .cng-action-group");
            int n = Math.min(chunks.count(), 12);
            StringBuilder markup = new StringBuilder();
            for (int i = 0; i < n; i++) {
                markup.append(chunks.nth(i).innerHTML());
            }
            html = markup.toString();
        } catch (Exception ignored) {
            // body text is enough for Submit / Approve labels
        }
        PromotionToolbarSnapshot snap = from(text, html);
        boolean publish = snap.publish() || visiblePublishIcon(page);
        if (publish == snap.publish()) {
            return snap;
        }
        return new PromotionToolbarSnapshot(
                snap.submitForApproval(),
                snap.approveAndPublish(),
                publish,
                snap.create(),
                snap.rawText());
    }

    private static boolean visiblePublishIcon(Page page) {
        Locator icons = page.locator(
                "img[src*='publishrule'], img[src*='publishRule'], [class*='publishrule']:visible");
        int n = Math.min(icons.count(), 10);
        for (int i = 0; i < n; i++) {
            try {
                if (icons.nth(i).isVisible()) {
                    return true;
                }
            } catch (Exception ignored) {
                // detached
            }
        }
        return false;
    }

    public static PromotionToolbarSnapshot from(String text, String html) {
        String visible = text == null ? "" : text;
        String markup = html == null ? "" : html;
        String lower = visible.toLowerCase(Locale.ROOT);
        String htmlLower = markup.toLowerCase(Locale.ROOT);
        boolean submit = lower.contains("submit for approval");
        boolean approve = lower.contains("approve and publish") || lower.contains("approve & publish");
        boolean publish = detectPublish(visible, lower, htmlLower, approve);
        boolean create = lower.matches("(?s).*\\bcreate\\b.*");
        return new PromotionToolbarSnapshot(submit, approve, publish, create, visible);
    }

    public void expectMakerCoupon() {
        if (!submitForApproval) {
            throw new RuntimeException("T1: expected Submit for approval on coupon promo. Toolbar:\n" + excerpt());
        }
        if (publish) {
            throw new RuntimeException("T1: Publish must be hidden on coupon promo (COUPON_ONLY). Toolbar:\n" + excerpt());
        }
        if (approveAndPublish) {
            throw new RuntimeException("T1: Maker must not see Approve & publish. Toolbar:\n" + excerpt());
        }
    }

    public void expectMakerCouponless() {
        if (!publish) {
            throw new RuntimeException("T2: expected Publish on coupon-less promo. Toolbar:\n" + excerpt());
        }
        if (submitForApproval) {
            throw new RuntimeException("T2: Submit for approval must be hidden without coupon. Toolbar:\n" + excerpt());
        }
    }

    public void expectOwnerSubmitted() {
        if (!approveAndPublish) {
            throw new RuntimeException("T4: expected Approve & publish for assigned Owner. Toolbar:\n" + excerpt());
        }
        if (submitForApproval) {
            throw new RuntimeException("T4: Owner must not see Submit for approval. Toolbar:\n" + excerpt());
        }
    }

    public String summary() {
        return "submit=" + submitForApproval
                + " publish=" + publish
                + " approve=" + approveAndPublish
                + " create=" + create;
    }

    public String excerpt() {
        String body = rawText == null ? "" : rawText.replaceAll("\\s+", " ").trim();
        return body.substring(0, Math.min(body.length(), 800));
    }

    private static boolean detectPublish(String visible, String lower, String htmlLower, boolean approve) {
        if (htmlLower.contains("publishrule") || htmlLower.contains("publishpromotion")) {
            return true;
        }
        String[] lines = visible.split("\\R");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.equalsIgnoreCase("Publish") || trimmed.equalsIgnoreCase("Publish rule")) {
                return true;
            }
        }
        if (lower.contains("title.rulecompilepromotionformoduleaction")) {
            return true;
        }
        if (approve) {
            return false;
        }
        return lower.matches("(?s).*\\bpublish\\b.*") && !lower.contains("unpublish");
    }
}
