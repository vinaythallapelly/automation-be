package com.automationhub.promotionapproval.browser;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.WaitForSelectorState;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Isolated promotion-approval Backoffice (principal {@code cagpromotionapprovalrole}).
 * Explorer: Marketing → Promotion Rules ({@code PromotionSourceRule}).
 * Collection simple-search is {@code description}, not code.
 */
@Component
public class PromotionApprovalActions {

    public void openPromotionRules(Page page) {
        page.locator(".z-tree, .yw-explorer-tree, .yw-perspective-container")
                .first()
                .waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE).setTimeout(25_000));
        page.waitForTimeout(600);
        Locator promoRow = treeRow(page, "Promotion Rules");
        if (promoRow.count() == 0) {
            expandMarketing(page);
            promoRow = treeRow(page, "Promotion Rules");
        }
        if (promoRow.count() == 0 && treeRow(page, "Promotion Source Rules").count() == 0) {
            throw new RuntimeException("Explorer has no Promotion Rules node. Tree:\n"
                    + safeText(page, ".z-tree, .yw-explorer-tree"));
        }
        Locator target = promoRow.count() > 0 ? promoRow : treeRow(page, "Promotion Source Rules");
        target.first().click(new Locator.ClickOptions().setForce(true));
        page.waitForTimeout(1200);
    }

    private boolean promotionCollectionReady(Page page) {
        return page.getByPlaceholder("Type to search").count() > 0
                && (page.getByText("Promotion Rules").count() > 0
                || page.getByText("Rule Properties").count() > 0
                || page.getByText("Conditions & Actions").count() > 0);
    }

    private void expandMarketing(Page page) {
        Locator marketing = treeRow(page, "Marketing");
        if (marketing.count() == 0) {
            return;
        }
        Locator icon = marketing.first().locator(".z-tree-icon, .z-dottree-icon, .z-tree-root-close, .z-tree-tee-plus");
        try {
            if (icon.count() > 0) {
                icon.first().click(new Locator.ClickOptions().setForce(true));
            } else {
                marketing.first().click(new Locator.ClickOptions().setForce(true));
            }
        } catch (Exception ignored) {
            // node may already be expanded
        }
        page.waitForTimeout(500);
    }

    private Locator treeRow(Page page, String name) {
        return page.locator(".z-treerow").filter(new Locator.FilterOptions().setHasText(name));
    }

    public void openPromotion(Page page, String code) {
        openPromotion(page, code, null);
    }

    public void openPromotion(Page page, String code, String pk) {
        if (!StringUtils.hasText(code) && !StringUtils.hasText(pk)) {
            throw new RuntimeException("Promotion code or pk is required");
        }
        if (!promotionCollectionReady(page)) {
            openPromotionRules(page);
        }
        waitUntilIdle(page);
        if (StringUtils.hasText(pk) && openByPk(page, pk, code)) {
            return;
        }
        if (StringUtils.hasText(code)) {
            searchList(page, code);
            waitUntilIdle(page);
            Locator row = page.locator(".yw-listview .z-listitem, .yw-coll-browser .z-listitem, tr.z-listitem:not(.yw-workflow-actions-list-item)")
                    .filter(new Locator.FilterOptions().setHasText(code));
            if (row.count() > 0) {
                row.first().dblclick(new Locator.DblclickOptions().setForce(true));
                waitUntilIdle(page);
                if (editorOpen(page, code)) {
                    return;
                }
                row.first().click();
                waitUntilIdle(page);
                if (editorOpen(page, code)) {
                    return;
                }
            }
        }
        throw new RuntimeException("Promotion not found in Promotion Rules list: " + code
                + " pk=" + pk
                + "\nSimple search uses description. Explorer:\n"
                + safeText(page, ".yw-listview, .z-listbox, body"));
    }

    public PromotionToolbarSnapshot toolbar(Page page) {
        page.waitForTimeout(800);
        return PromotionToolbarSnapshot.from(page);
    }

    public boolean editorLooksEditable(Page page) {
        String html = page.content().toLowerCase();
        boolean readonly = html.contains("ye-readonly") || html.contains("yw-editorarea-readonly");
        Locator save = page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Save"));
        return !readonly && save.count() > 0;
    }

    public void submitForApproval(Page page) {
        Locator submit = page.getByText("Submit for approval");
        if (submit.count() == 0) {
            throw new RuntimeException("Submit for approval is not visible.");
        }
        submit.first().click();
        Locator dialog = page.locator(".z-window").filter(new Locator.FilterOptions()
                .setHasText("Control Owners"));
        if (dialog.count() == 0) {
            dialog = page.locator(".z-window").filter(new Locator.FilterOptions()
                    .setHasText("Promotion:"));
        }
        try {
            dialog.first().waitFor(new Locator.WaitForOptions()
                    .setState(WaitForSelectorState.VISIBLE)
                    .setTimeout(15_000));
        } catch (RuntimeException ex) {
            throw new RuntimeException("Submit for approval dialog did not open. Body:\n"
                    + safeText(page, "body"), ex);
        }
        Locator combo = dialog.locator("input.z-combobox-input");
        if (combo.count() > 0) {
            combo.last().click(new Locator.ClickOptions().setForce(true));
            page.waitForTimeout(400);
            Locator owner = page.locator(".z-comboitem").filter(new Locator.FilterOptions()
                    .setHasText("emp.promoowner"));
            if (owner.count() == 0) {
                owner = page.locator(".z-comboitem");
            }
            if (owner.count() == 0) {
                throw new RuntimeException("Submit dialog has no Control Owner options");
            }
            owner.first().click(new Locator.ClickOptions().setForce(true));
        }
        Locator confirm = dialog.getByText("Submit", new Locator.GetByTextOptions().setExact(true));
        if (confirm.count() == 0) {
            confirm = dialog.locator("button:has-text('Submit'), .z-button:has-text('Submit')");
        }
        if (confirm.count() == 0) {
            throw new RuntimeException("Submit dialog has no Submit button. Dialog:\n"
                    + safeText(page, ".z-window"));
        }
        confirm.last().click(new Locator.ClickOptions().setForce(true));
        page.waitForTimeout(1500);
        clickIfPresent(page, "OK");
        clickIfPresent(page, "Yes");
        waitUntilIdle(page);
    }

    public Locator submitDialog(Page page) {
        Locator submit = page.getByText("Submit for approval");
        if (submit.count() == 0) {
            throw new RuntimeException("Submit for approval is not visible.");
        }
        submit.first().click();
        Locator dialog = page.locator(".z-window").filter(new Locator.FilterOptions()
                .setHasText("Control Owners"));
        if (dialog.count() == 0) {
            dialog = page.locator(".z-window").filter(new Locator.FilterOptions()
                    .setHasText("Promotion:"));
        }
        dialog.first().waitFor(new Locator.WaitForOptions()
                .setState(WaitForSelectorState.VISIBLE)
                .setTimeout(15_000));
        return dialog.first();
    }

    public boolean submitOwnerComboReadonly(Page page, Locator dialog) {
        Locator combo = dialog.locator("input.z-combobox-input");
        if (combo.count() == 0) {
            return false;
        }
        String readonly = combo.last().getAttribute("readonly");
        return readonly != null && !readonly.isBlank() && !"false".equalsIgnoreCase(readonly);
    }

    public java.util.List<String> submitOwnerOptions(Page page, Locator dialog) {
        java.util.List<String> items = new java.util.ArrayList<>();
        Locator combo = dialog.locator("input.z-combobox-input");
        if (combo.count() == 0) {
            return items;
        }
        combo.last().click(new Locator.ClickOptions().setForce(true));
        page.waitForTimeout(500);
        Locator opts = page.locator(".z-combobox-popup:visible .z-comboitem, .z-comboitem");
        int n = Math.min(opts.count(), 30);
        for (int i = 0; i < n; i++) {
            try {
                if (opts.nth(i).isVisible()) {
                    String text = opts.nth(i).innerText();
                    if (StringUtils.hasText(text)) {
                        items.add(text.trim());
                    }
                }
            } catch (Exception ignored) {
                // detached item
            }
        }
        page.keyboard().press("Escape");
        return items;
    }

    public void closeSubmitDialog(Page page, Locator dialog) {
        Locator cancel = dialog.getByText("Cancel", new Locator.GetByTextOptions().setExact(true));
        if (cancel.count() > 0) {
            cancel.last().click(new Locator.ClickOptions().setForce(true));
        } else {
            page.keyboard().press("Escape");
        }
        page.waitForTimeout(400);
    }

    /**
     * AC5.3: open Submit dialog and confirm without picking a Control Owner.
     * @return validation / dialog text (expected to contain the select-required message)
     */
    public String submitWithoutSelectingOwner(Page page) {
        if (page.getByText("Submit for approval").count() == 0) {
            throw new RuntimeException("AC5.3: editor must show Submit for approval before opening dialog. Body:\n"
                    + safeText(page, "body"));
        }
        Locator dialog = submitDialog(page);
        // Readonly combobox: open popup and press Escape without choosing an item so selection stays empty.
        Locator combo = dialog.locator("input.z-combobox-input");
        if (combo.count() > 0) {
            combo.last().click(new Locator.ClickOptions().setForce(true));
            page.waitForTimeout(300);
            page.keyboard().press("Escape");
            page.waitForTimeout(200);
            // If ZK still shows a selected value (single-owner auto-pick), clear via JS value wipe + blur.
            try {
                combo.last().evaluate("el => { el.value=''; el.dispatchEvent(new Event('input',{bubbles:true})); el.dispatchEvent(new Event('change',{bubbles:true})); }");
            } catch (Exception ignored) {
                // best-effort clear
            }
            page.waitForTimeout(200);
        }
        Locator confirm = dialog.getByText("Submit", new Locator.GetByTextOptions().setExact(true));
        if (confirm.count() == 0) {
            confirm = dialog.locator("button:has-text('Submit'), .z-button:has-text('Submit')");
        }
        if (confirm.count() == 0) {
            throw new RuntimeException("Submit dialog has no Submit button for AC5.3. Dialog:\n"
                    + dialog.innerText());
        }
        confirm.last().click(new Locator.ClickOptions().setForce(true));
        page.waitForTimeout(800);
        String text;
        try {
            text = dialog.innerText();
        } catch (Exception ex) {
            text = safeText(page, ".z-window");
        }
        return text;
    }

    /** AC5.1: Approval tab fields after successful submit. */
    public ApprovalSubmissionSnapshot approvalSubmission(Page page) {
        openApprovalTab(page);
        page.waitForTimeout(500);
        String body = visibleBody(page);
        StringBuilder values = new StringBuilder(body);
        // Readonly ZK inputs (Unique Identifier / approvalRequestId) are often absent from innerText.
        Locator inputs = page.locator(".z-window input, .yw-editorarea input, .ye-editor-area input, input.z-textbox, input.z-combobox-input");
        int n = Math.min(inputs.count(), 80);
        for (int i = 0; i < n; i++) {
            try {
                String val = inputs.nth(i).inputValue();
                if (StringUtils.hasText(val)) {
                    values.append('\n').append(val.trim());
                }
            } catch (Exception ignored) {
                // detached / non-input
            }
        }
        String haystack = values.toString();
        java.util.regex.Matcher id = java.util.regex.Pattern.compile("PR-[0-9a-fA-F-]{8,}").matcher(haystack);
        String requestId = id.find() ? id.group() : "";
        String lower = haystack.toLowerCase(java.util.Locale.ROOT);
        boolean submitted = lower.contains("submitted");
        boolean hasMaker = lower.contains("emp.promomaker")
                || lower.contains("promotion maker")
                || lower.contains("submitted by");
        boolean hasOwner = lower.contains("emp.promoowner")
                || lower.contains("promotion contro")
                || lower.contains("control owner");
        return new ApprovalSubmissionSnapshot(requestId, submitted, hasMaker, hasOwner, haystack);
    }

    /**
     * AC7.1 / Req 6: Save must be blocked (disabled or hidden) while Submitted for Approval.
     */
    public boolean saveBlockedWhileSubmitted(Page page) {
        String html = "";
        try {
            html = page.content().toLowerCase(java.util.Locale.ROOT);
        } catch (Exception ignored) {
            // body checks below
        }
        if (html.contains("ye-readonly") || html.contains("yw-editorarea-readonly")) {
            return true;
        }
        Locator save = page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Save"));
        if (save.count() == 0) {
            save = page.locator(".z-button:has-text('Save')");
        }
        if (save.count() == 0) {
            return true; // hidden counts as blocked per requirement
        }
        Locator btn = save.last();
        try {
            if (!btn.isVisible()) {
                return true;
            }
            String disabled = btn.getAttribute("disabled");
            String aria = btn.getAttribute("aria-disabled");
            String cls = btn.getAttribute("class");
            if (disabled != null && !"false".equalsIgnoreCase(disabled)) {
                return true;
            }
            if ("true".equalsIgnoreCase(aria)) {
                return true;
            }
            if (cls != null && (cls.contains("disabled") || cls.contains("z-button-disabled"))) {
                return true;
            }
        } catch (Exception ignored) {
            return true;
        }
        return false;
    }

    public void save(Page page) {
        Locator save = page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Save"));
        if (save.count() == 0) {
            save = page.locator(".z-button:has-text('Save')");
        }
        if (save.count() > 0) {
            save.last().click(new Locator.ClickOptions().setForce(true));
            waitUntilIdle(page);
            page.waitForTimeout(800);
        }
    }

    /**
     * Story 13: change a content field so SAP forks a new draft version.
     * Tries Name, then Priority, then Description. Fork creates a new code ({@code base-uuid8});
     * call {@link #readEditorCode(Page)} after save.
     */
    public void bumpPriorityAndSave(Page page) {
        Locator tab = page.getByText("Rule Properties", new Page.GetByTextOptions().setExact(true));
        if (tab.count() > 0) {
            tab.last().click(new Locator.ClickOptions().setForce(true));
            page.waitForTimeout(500);
        }
        if (tryBumpTextField(page, "Name", " hub-fork-" + System.currentTimeMillis() % 100000)) {
            save(page);
            waitUntilIdle(page);
            page.waitForTimeout(1500);
            return;
        }
        if (tryBumpIntField(page, "Priority")) {
            save(page);
            waitUntilIdle(page);
            page.waitForTimeout(1500);
            return;
        }
        if (tryBumpTextField(page, "Description", " hub-fork")) {
            save(page);
            waitUntilIdle(page);
            page.waitForTimeout(1500);
            return;
        }
        throw new RuntimeException("Could not find Name/Priority/Description field to edit for version fork");
    }

    private boolean tryBumpTextField(Page page, String label, String suffix) {
        Locator box = fieldNearLabel(page, label);
        if (box == null) {
            return false;
        }
        String current;
        try {
            current = box.inputValue();
        } catch (Exception ex) {
            try {
                current = box.innerText();
            } catch (Exception ex2) {
                current = "";
            }
        }
        box.click(new Locator.ClickOptions().setForce(true));
        page.keyboard().press("ControlOrMeta+A");
        page.keyboard().insertText((current == null ? "" : current) + suffix);
        page.waitForTimeout(300);
        return true;
    }

    private boolean tryBumpIntField(Page page, String label) {
        Locator box = fieldNearLabel(page, label);
        if (box == null) {
            return false;
        }
        String current;
        try {
            current = box.inputValue();
        } catch (Exception ex) {
            current = "0";
        }
        int next;
        try {
            next = Integer.parseInt(current == null || current.isBlank() ? "0" : current.trim()) + 1;
        } catch (NumberFormatException ex) {
            next = 1;
        }
        box.click(new Locator.ClickOptions().setForce(true));
        page.keyboard().press("ControlOrMeta+A");
        page.keyboard().insertText(String.valueOf(next));
        page.waitForTimeout(300);
        return true;
    }

    private Locator fieldNearLabel(Page page, String label) {
        Locator byLabel = page.getByLabel(label, new Page.GetByLabelOptions().setExact(true));
        if (byLabel.count() > 0) {
            return byLabel.first();
        }
        Locator labeled = page.getByText(label, new Page.GetByTextOptions().setExact(true));
        int n = Math.min(labeled.count(), 10);
        for (int i = 0; i < n; i++) {
            try {
                if (!labeled.nth(i).isVisible()) {
                    continue;
                }
            } catch (Exception ignored) {
                continue;
            }
            Locator row = labeled.nth(i).locator(
                    "xpath=ancestor::*[contains(@class,'ye-') or contains(@class,'yw-') or contains(@class,'z-row') or contains(@class,'z-hbox') or contains(@class,'z-vlayout')][1]");
            Locator field = row.locator("input.z-textbox:visible, input.z-intbox:visible, textarea:visible, input[type='text']:visible");
            if (field.count() == 0) {
                // sibling / following input
                field = labeled.nth(i).locator(
                        "xpath=following::input[contains(@class,'z-textbox') or contains(@class,'z-intbox') or @type='text'][1]");
            }
            if (field.count() > 0) {
                return field.first();
            }
        }
        return null;
    }

    /** Reads the Code input from the open promotion editor (useful after a fork). */
    public String readEditorCode(Page page) {
        Locator labeled = page.getByText("Code", new Page.GetByTextOptions().setExact(true));
        if (labeled.count() > 0) {
            for (int i = 0; i < Math.min(labeled.count(), 8); i++) {
                Locator row = labeled.nth(i).locator(
                        "xpath=ancestor::*[contains(@class,'ye-') or contains(@class,'yw-') or contains(@class,'z-row')][1]");
                Locator field = row.locator("input.z-textbox, input[type='text']");
                if (field.count() > 0) {
                    try {
                        String val = field.first().inputValue();
                        if (StringUtils.hasText(val)) {
                            return val.trim();
                        }
                    } catch (Exception ignored) {
                        // try next
                    }
                }
            }
        }
        Locator byLabel = page.getByLabel("Code");
        if (byLabel.count() > 0) {
            try {
                String val = byLabel.first().inputValue();
                if (StringUtils.hasText(val)) {
                    return val.trim();
                }
            } catch (Exception ignored) {
                // fall through
            }
        }
        return "";
    }

    public void unpublish(Page page) {
        Locator unpublish = page.getByText("Unpublish", new Page.GetByTextOptions().setExact(true));
        if (unpublish.count() == 0) {
            throw new RuntimeException("Unpublish is not visible.");
        }
        unpublish.last().click(new Locator.ClickOptions().setForce(true));
        page.waitForTimeout(600);
        Locator dialog = page.locator(".z-window").filter(new Locator.FilterOptions().setHasText("Unpublish"));
        if (dialog.count() > 0) {
            Locator yes = dialog.getByText("Yes", new Locator.GetByTextOptions().setExact(true));
            if (yes.count() == 0) {
                yes = dialog.locator("button:has-text('Yes'), .z-button:has-text('Yes'), button:has-text('OK'), .z-button:has-text('OK')");
            }
            if (yes.count() > 0) {
                yes.last().click(new Locator.ClickOptions().setForce(true));
            }
        } else {
            clickIfPresent(page, "Yes");
            clickIfPresent(page, "OK");
        }
        waitUntilIdle(page);
        page.waitForTimeout(1000);
    }

    public void openApprovalTab(Page page) {
        Locator tab = page.getByText("Approval", new Page.GetByTextOptions().setExact(true));
        if (tab.count() > 0) {
            tab.last().click(new Locator.ClickOptions().setForce(true));
            page.waitForTimeout(600);
        }
    }

    public String visibleBody(Page page) {
        try {
            return page.locator("body").innerText();
        } catch (Exception ex) {
            return "";
        }
    }

    public boolean hasApprovalStatus(Page page, String... needles) {
        openApprovalTab(page);
        String body = visibleBody(page).toLowerCase(java.util.Locale.ROOT);
        for (String needle : needles) {
            if (body.contains(needle.toLowerCase(java.util.Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    public void reject(Page page, String reason) {
        Locator reject = page.getByText("Reject", new Page.GetByTextOptions().setExact(true));
        if (reject.count() == 0) {
            throw new RuntimeException("Reject is not visible.");
        }
        reject.first().click();
        Locator dialog = page.locator(".z-window").filter(new Locator.FilterOptions().setHasText("Reject"));
        dialog.first().waitFor(new Locator.WaitForOptions()
                .setState(WaitForSelectorState.VISIBLE)
                .setTimeout(15_000));
        Locator box = dialog.getByPlaceholder("Rejection reason");
        if (box.count() == 0) {
            box = dialog.locator("textarea, input.z-textbox, .z-textbox");
        }
        if (box.count() == 0) {
            throw new RuntimeException("Reject dialog has no reason field");
        }
        box.first().click(new Locator.ClickOptions().setForce(true));
        page.keyboard().press("ControlOrMeta+A");
        page.keyboard().insertText(reason);
        Locator confirm = dialog.getByText("Reject", new Locator.GetByTextOptions().setExact(true));
        confirm.last().click(new Locator.ClickOptions().setForce(true));
        waitUntilIdle(page);
        page.waitForTimeout(800);
        if (page.getByText("rejection reason is required").count() > 0
                && page.getByText("rejection reason is required").first().isVisible()) {
            throw new RuntimeException("Reject reason did not stick in the dialog");
        }
        String body = visibleBody(page);
        if (!body.contains("Rejected") && !body.contains(reason)) {
            try {
                dialog.first().waitFor(new Locator.WaitForOptions()
                        .setState(WaitForSelectorState.HIDDEN)
                        .setTimeout(10_000));
            } catch (RuntimeException ex) {
                throw new RuntimeException("Reject dialog stayed open. Body:\n" + body, ex);
            }
        }
        clickIfPresent(page, "OK");
    }

    public void approveAndPublish(Page page) {
        Locator approve = page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Approve and publish"));
        if (approve.count() == 0) {
            approve = page.getByText("Approve and publish", new Page.GetByTextOptions().setExact(true));
        }
        if (approve.count() == 0) {
            approve = page.getByText("Approve & publish");
        }
        if (approve.count() == 0) {
            throw new RuntimeException("Approve and publish is not visible.");
        }
        approve.last().click(new Locator.ClickOptions().setForce(true));
        Locator dialog = page.locator(".z-window").filter(new Locator.FilterOptions()
                .setHasText("Approve and publish"));
        dialog.first().waitFor(new Locator.WaitForOptions()
                .setState(WaitForSelectorState.VISIBLE)
                .setTimeout(15_000));
        Locator yes = dialog.getByText("Yes", new Locator.GetByTextOptions().setExact(true));
        if (yes.count() == 0) {
            yes = dialog.locator("button:has-text('Yes'), .z-button:has-text('Yes')");
        }
        if (yes.count() == 0) {
            throw new RuntimeException("Approve confirmation has no Yes button. Dialog:\n" + dialog.innerText());
        }
        yes.last().click(new Locator.ClickOptions().setForce(true));
        try {
            dialog.first().waitFor(new Locator.WaitForOptions()
                    .setState(WaitForSelectorState.HIDDEN)
                    .setTimeout(20_000));
        } catch (RuntimeException ignored) {
            clickIfPresent(page, "OK");
        }
        waitUntilIdle(page);
        page.waitForTimeout(1500);
    }

    public void resendApprovalEmail(Page page) {
        Locator resend = page.getByText("Resend approval email");
        if (resend.count() == 0) {
            throw new RuntimeException("Resend approval email is not visible.");
        }
        resend.first().click(new Locator.ClickOptions().setForce(true));
        page.waitForTimeout(800);
        Locator dialog = page.locator(".z-window").filter(new Locator.FilterOptions()
                .setHasText("Resend"));
        if (dialog.count() > 0) {
            Locator yes = dialog.getByText("Yes", new Locator.GetByTextOptions().setExact(true));
            if (yes.count() == 0) {
                yes = dialog.locator("button:has-text('Yes'), .z-button:has-text('Yes')");
            }
            if (yes.count() > 0) {
                yes.last().click(new Locator.ClickOptions().setForce(true));
            } else {
                clickIfPresent(page, "OK");
            }
        } else {
            clickIfPresent(page, "Yes");
            clickIfPresent(page, "OK");
        }
        waitUntilIdle(page);
        page.waitForTimeout(800);
    }

    public boolean decideHidden(Page page) {
        Locator decide = page.getByText("Decide", new Page.GetByTextOptions().setExact(true));
        return decide.count() == 0 || !decide.first().isVisible();
    }

    private boolean openByPk(Page page, String pk, String code) {
        String base = page.url().split("#")[0];
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        page.navigate(base + "/#sapopen?type=PromotionSourceRule&pk=" + pk.trim());
        waitUntilIdle(page);
        page.waitForTimeout(1500);
        return editorOpen(page, code);
    }

    private boolean editorOpen(Page page, String expectedCode) {
        String body;
        try {
            body = page.locator("body").innerText();
        } catch (Exception ex) {
            return false;
        }
        if (StringUtils.hasText(expectedCode) && !body.contains(expectedCode)) {
            return false;
        }
        Locator caption = page.locator(".yw-listbox-caption, .yw-editorarea-caption, .ye-editor-caption, [class*='editorarea']");
        if (StringUtils.hasText(expectedCode) && caption.getByText(expectedCode).count() == 0
                && page.locator("input[value='" + expectedCode + "']").count() == 0) {
            return body.contains(expectedCode + " [") || body.contains("/UNPUBLISHED/") || body.contains("/PENDING");
        }
        return page.getByText("Submit for approval").count() > 0
                || page.getByText("Approve and publish").count() > 0
                || page.getByText("Approve & publish").count() > 0
                || page.getByText("Rule Properties").count() > 0;
    }

    private void waitUntilIdle(Page page) {
        for (int i = 0; i < 40; i++) {
            boolean busy = page.locator(".z-loading:visible, .z-apply-loading:visible, .z-loading-indicator:visible").count() > 0;
            if (!busy) {
                Locator processing = page.getByText("Processing...");
                busy = processing.count() > 0 && processing.first().isVisible();
            }
            if (!busy) {
                return;
            }
            page.waitForTimeout(250);
        }
    }

    private void searchList(Page page, String query) {
        Locator search = page.getByPlaceholder("Type to search");
        if (search.count() == 0) {
            search = page.locator(
                    "input.yw-textsearch-searchbox:visible, "
                            + ".yw-listview-search input:visible, "
                            + "input.z-bandbox-input:visible, "
                            + "input.z-textbox:visible:not([placeholder='Filter queries']):not([placeholder='Filter attributes'])");
        }
        if (search.count() == 0) {
            throw new RuntimeException("No visible Promotion Rules search box");
        }
        search.first().click();
        search.first().fill(query, new Locator.FillOptions().setForce(true));
        search.first().press("Enter");
        page.waitForTimeout(800);
        Locator go = page.locator("button:has(img), .z-bandbox-button, [title='Search']").first();
        if (go.count() > 0) {
            try {
                go.click(new Locator.ClickOptions().setTimeout(2_000));
            } catch (Exception ignored) {
                // Enter is enough on some skins
            }
        }
        waitUntilIdle(page);
    }

    private boolean clickTree(Page page, String name) {
        Locator row = page.locator(".z-treerow").filter(new Locator.FilterOptions().setHasText(name));
        if (row.count() == 0) {
            Locator cell = page.locator(".z-treecell").getByText(name, new Locator.GetByTextOptions().setExact(true));
            if (cell.count() == 0) {
                return false;
            }
            try {
                cell.first().click(new Locator.ClickOptions().setForce(true));
                page.waitForTimeout(400);
                return true;
            } catch (Exception ex) {
                return false;
            }
        }
        try {
            row.first().click(new Locator.ClickOptions().setForce(true));
            page.waitForTimeout(400);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    private boolean clickIfPresent(Page page, String text) {
        Locator locator = page.getByText(text);
        if (locator.count() == 0) {
            return false;
        }
        try {
            locator.first().click();
            page.waitForTimeout(400);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    private String safeText(Page page, String selector) {
        try {
            Locator locator = page.locator(selector).first();
            if (locator.count() == 0) {
                return page.locator("body").innerText();
            }
            String text = locator.innerText();
            return text.length() > 1200 ? text.substring(0, 1200) : text;
        } catch (Exception ex) {
            return "(could not read: " + ex.getMessage() + ")";
        }
    }
}
