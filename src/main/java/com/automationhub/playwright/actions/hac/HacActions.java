package com.automationhub.playwright.actions.hac;

import com.automationhub.config.UatProperties;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.WaitForSelectorState;
import com.microsoft.playwright.options.WaitUntilState;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
@RequiredArgsConstructor
public class HacActions {

    private final UatProperties uatProperties;

    public void open(Page page) {
        open(page, uatProperties.getHac().getUrl());
    }

    public void open(Page page, String hacUrl) {
        String url = StringUtils.hasText(hacUrl) ? hacUrl : uatProperties.getHac().getUrl();
        page.navigate(url, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
    }

    public void login(Page page) {
        login(page, uatProperties.getHac().getUsername(), uatProperties.getHac().getPassword());
    }

    public void login(Page page, String username, String password) {
        if (!StringUtils.hasText(username) || !StringUtils.hasText(password)) {
            throw new RuntimeException("HAC credentials missing. Set hacUsername/hacPassword on the Postman run, or UAT_HAC_USER / UAT_HAC_PASSWORD.");
        }
        if (page.locator("#j_username, input[name='j_username']").count() > 0) {
            page.locator("#j_username, input[name='j_username']").first().fill(username);
            page.locator("#j_password, input[name='j_password']").first().fill(password);
            page.locator("button[type='submit'], input[type='submit']").first().click();
            page.waitForLoadState();
            page.waitForTimeout(500);
        }
        if (page.locator("#j_username, input[name='j_username']").count() > 0) {
            throw new RuntimeException("HAC login failed for user " + username + " at " + page.url());
        }
    }

    public String flexibleSearch(Page page, String query) {
        return flexibleSearch(page, query, uatProperties.getHac().getUrl());
    }

    public String flexibleSearch(Page page, String query, String hacUrl) {
        String flexUrl = openConsole(page, hacUrl, "/console/flexsearch",
                uatProperties.getHac().getUsername(), uatProperties.getHac().getPassword());
        page.locator("#nav-tab-1").click();
        setCodeMirrorValue(page, "#flexibleSearchQueryWrapper .CodeMirror", query);
        page.locator("#buttonSubmit1").click();

        page.locator("#queryResultTable")
                .or(page.locator("#exception:visible"))
                .first()
                .waitFor(new Locator.WaitForOptions()
                        .setState(WaitForSelectorState.ATTACHED)
                        .setTimeout(45_000));

        if (page.locator("#nav-tab-3").count() > 0) {
            page.locator("#nav-tab-3").click();
        }
        String exception = visibleText(page, "#exception:visible #exceptionMessage");
        if (!StringUtils.hasText(exception)) {
            exception = visibleText(page, "#exceptionMessage");
        }
        if (page.locator("#exception:visible").count() > 0 && StringUtils.hasText(exception)) {
            throw new RuntimeException("Flexible Search error: " + exception);
        }
        String table = visibleText(page, "#queryResultTable tbody");
        if (!StringUtils.hasText(table)) {
            table = visibleText(page, "#queryResultTable, #queryResult");
        }
        if (!StringUtils.hasText(table)) {
            throw new RuntimeException("Flexible Search returned no result rows for: " + query);
        }
        return table;
    }

    public String importImpex(Page page, String impex) {
        return importImpex(page, impex, uatProperties.getHac().getUrl(), true,
                uatProperties.getHac().getUsername(), uatProperties.getHac().getPassword(), 90);
    }

    public String importImpex(Page page, String impex, String hacUrl, boolean enableCodeExecution,
                              String username, String password, int timeoutSeconds) {
        String impexUrl = openConsole(page, hacUrl, "/console/impex/import", username, password);
        assertImpexImportPage(page, impexUrl);
        if (page.locator("a[href='#tabs-1']").count() > 0) {
            page.locator("a[href='#tabs-1']").first().click();
        }
        setCodeExecution(page, enableCodeExecution);
        setCodeMirrorValue(page, "#tabs-1 #textarea-container .CodeMirror, #textarea-container .CodeMirror, #script", impex);
        Locator importButton = page.locator(
                "#contentForm input[type='submit']:not(#validate), input[value='Import content']");
        importButton.first().click();
        page.waitForLoadState();
        if (page.url().contains("/console/scripting")) {
            throw new RuntimeException("HAC switched to Scripting Manager after Import content. Stay on ImpEx Import.");
        }
        String body = "";
        int wait = Math.max(timeoutSeconds, 30);
        for (int i = 0; i < wait; i++) {
            page.waitForTimeout(1000);
            if (page.locator("#spinner:visible").count() > 0) {
                continue;
            }
            body = page.locator("body").innerText();
            String lower = body.toLowerCase();
            if (lower.contains("import finished") || lower.contains("import complete")
                    || lower.contains("impex import successfully") || lower.contains("notification")) {
                break;
            }
            if (lower.contains("import failed") || (lower.contains("error") && lower.contains("impex"))) {
                break;
            }
        }
        if (!StringUtils.hasText(body)) {
            body = page.locator("body").innerText();
        }
        String lower = body.toLowerCase();
        if (lower.contains("import failed") || (lower.contains("error") && lower.contains("unresolved"))) {
            throw new RuntimeException("ImpEx import failed: " + body);
        }
        return body;
    }

    private void assertImpexImportPage(Page page, String impexUrl) {
        String url = page.url() == null ? "" : page.url();
        if (url.contains("/console/scripting")) {
            throw new RuntimeException("HAC opened Scripting Manager instead of ImpEx Import: " + url);
        }
        if (!url.contains("/impex/import") && page.locator("h2:has-text('ImpEx Import')").count() == 0) {
            page.navigate(impexUrl, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
            url = page.url() == null ? "" : page.url();
        }
        page.locator("h2:has-text('ImpEx Import'), #contentForm, #script")
                .first()
                .waitFor(new Locator.WaitForOptions()
                        .setState(WaitForSelectorState.ATTACHED)
                        .setTimeout(20_000));
        url = page.url() == null ? "" : page.url();
        if (url.contains("/console/scripting")) {
            throw new RuntimeException("HAC opened Scripting Manager instead of ImpEx Import: " + url);
        }
        if (!url.contains("/impex/import") && page.locator("h2:has-text('ImpEx Import')").count() == 0) {
            throw new RuntimeException("Expected HAC ImpEx Import (" + impexUrl + ") but URL was " + url);
        }
    }

    private void setCodeExecution(Page page, boolean enable) {
        Locator box = page.locator("#enableCodeExecution, input[name='enableCodeExecution'], input[id*='codeExecution']");
        if (box.count() == 0) {
            Locator label = page.locator("label:has-text('Enable code execution'), label:has-text('code execution')");
            if (label.count() == 0) {
                return;
            }
            boolean checked = label.first().getAttribute("class") != null
                    && label.first().getAttribute("class").toLowerCase().contains("active");
            if (checked != enable) {
                label.first().click(new Locator.ClickOptions().setForce(true));
            }
            return;
        }
        Locator checkbox = box.first();
        if (checkbox.isChecked() == enable) {
            return;
        }
        Locator visibleSwitch = page.locator("label[for='enableCodeExecution'], .onoffswitch-label");
        try {
            if (visibleSwitch.count() > 0) {
                visibleSwitch.first().click(new Locator.ClickOptions().setForce(true));
            }
        } catch (Exception ignored) {
            // fall through
        }
        if (checkbox.isChecked() != enable) {
            checkbox.setChecked(enable, new Locator.SetCheckedOptions().setForce(true));
        }
    }

    public String executeGroovy(Page page, String script) {
        return executeGroovy(page, script, uatProperties.getHac().getUrl(), false, 90);
    }

    public String executeGroovy(Page page, String script, String hacUrl, boolean commit, int timeoutSeconds) {
        return executeGroovy(page, script, hacUrl, commit, timeoutSeconds,
                uatProperties.getHac().getUsername(), uatProperties.getHac().getPassword());
    }

    public String executeGroovy(Page page, String script, String hacUrl, boolean commit, int timeoutSeconds,
                                String username, String password) {
        openConsole(page, hacUrl, "/console/scripting", username, password);
        if (page.locator("#scriptType").count() > 0) {
            try {
                page.locator("#scriptType").selectOption("groovy");
            } catch (Exception ignored) {
                // HAC already defaults to groovy
            }
        }
        setCommit(page, commit);
        setScriptEditorValue(page, script);
        page.locator("#executeButton").click();

        String result = "";
        String output = "";
        String stack = "";
        int wait = Math.max(timeoutSeconds, 30);
        for (int i = 0; i < wait; i++) {
            page.waitForTimeout(1000);
            boolean spinning = page.locator("#spinner:visible").count() > 0;
            if (spinning) {
                continue;
            }
            if (page.locator("#nav-tabs-output").count() > 0) {
                page.locator("#nav-tabs-output").click();
            }
            output = firstText(page, "#output", "#console");
            if (page.locator("#nav-tabs-result").count() > 0) {
                page.locator("#nav-tabs-result").click();
            }
            result = visibleText(page, "#result");
            if (page.locator("#nav-tabs-stacktrace").count() > 0) {
                page.locator("#nav-tabs-stacktrace").click();
            }
            stack = visibleText(page, "#stacktrace");
            if (StringUtils.hasText(stack) || StringUtils.hasText(result) || StringUtils.hasText(output)) {
                break;
            }
        }
        String combined = joinSections(output, result, stack);
        if (StringUtils.hasText(stack) && stack.toLowerCase().contains("exception") && !StringUtils.hasText(output) && !StringUtils.hasText(result)) {
            throw new RuntimeException("HAC groovy failed:\n" + stack);
        }
        if (!StringUtils.hasText(combined)) {
            throw new RuntimeException("HAC groovy returned an empty result");
        }
        return combined;
    }

    /**
     * HAC Commit is an on/off switch: {@code #commitCheckbox} is in the DOM but CSS-hidden.
     * Playwright's default click waits for visibility and times out.
     */
    private void setCommit(Page page, boolean commit) {
        Locator box = page.locator("#commitCheckbox, #commit, input.onoffswitch-checkbox, input[name='commit']");
        if (box.count() == 0) {
            Locator label = page.locator("label:has-text('Commit')");
            if (label.count() > 0) {
                boolean checked = label.first().getAttribute("class") != null
                        && label.first().getAttribute("class").toLowerCase().contains("active");
                if (checked != commit) {
                    label.first().click(new Locator.ClickOptions().setForce(true));
                }
            }
            return;
        }
        Locator checkbox = box.first();
        checkbox.waitFor(new Locator.WaitForOptions()
                .setState(WaitForSelectorState.ATTACHED)
                .setTimeout(15_000));
        if (checkbox.isChecked() == commit) {
            return;
        }
        Locator visibleSwitch = page.locator("label[for='commitCheckbox'], .onoffswitch-label, .onoffswitch");
        try {
            if (visibleSwitch.count() > 0) {
                visibleSwitch.first().click(new Locator.ClickOptions().setForce(true));
            }
        } catch (Exception ignored) {
            // fall through to forced checkbox
        }
        if (checkbox.isChecked() != commit) {
            checkbox.setChecked(commit, new Locator.SetCheckedOptions().setForce(true));
        }
    }

    private String firstText(Page page, String... selectors) {
        for (String selector : selectors) {
            String text = visibleText(page, selector);
            if (StringUtils.hasText(text)) {
                return text;
            }
        }
        return "";
    }

    private String joinSections(String output, String result, String stack) {
        StringBuilder body = new StringBuilder();
        if (StringUtils.hasText(output)) {
            body.append("=== OUTPUT ===\n").append(output.trim());
        }
        if (StringUtils.hasText(result)) {
            if (!body.isEmpty()) {
                body.append("\n\n");
            }
            body.append("=== RESULT ===\n").append(result.trim());
        }
        if (StringUtils.hasText(stack)) {
            if (!body.isEmpty()) {
                body.append("\n\n");
            }
            body.append("=== STACK ===\n").append(stack.trim());
        }
        return body.toString();
    }

    /**
     * Local 2211 HAC is mounted at {@code /}, not {@code /hac}. If {@code .../hac/console/...}
     * 404s, retry the same path on the host root.
     */
    private String openConsole(Page page, String hacUrl, String consolePath, String username, String password) {
        String base = trimSlash(StringUtils.hasText(hacUrl) ? hacUrl : uatProperties.getHac().getUrl());
        String url = base + consolePath;
        navigateAndLogin(page, url, username, password);
        if (hacMissing(page) && base.toLowerCase().endsWith("/hac")) {
            url = base.substring(0, base.length() - 4) + consolePath;
            navigateAndLogin(page, url, username, password);
        }
        if ("/console/scripting".equals(consolePath)) {
            Locator execute = page.locator("#executeButton, button#execute, input#executeButton");
            try {
                execute.first().waitFor(new Locator.WaitForOptions()
                        .setState(WaitForSelectorState.ATTACHED)
                        .setTimeout(45_000));
            } catch (RuntimeException ex) {
                throw new RuntimeException("HAC scripting console did not load at " + page.url()
                        + " title=" + safeTitle(page), ex);
            }
        }
        return url;
    }

    private void navigateAndLogin(Page page, String url, String username, String password) {
        page.navigate(url, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
        if (page.locator("#j_username, input[name='j_username']").count() > 0) {
            login(page, username, password);
            page.navigate(url, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
        }
    }

    private boolean hacMissing(Page page) {
        String title = safeTitle(page).toLowerCase();
        return title.contains("404") || title.contains("not found");
    }

    /**
     * HAC CSP blocks Playwright page.evaluate (unsafe-eval). Type into CodeMirror when it
     * is present so Execute reads the new script; otherwise fill the hidden textarea.
     */
    private void setScriptEditorValue(Page page, String value) {
        Locator cm = page.locator("#textarea-container .CodeMirror, .CodeMirror, .ace_editor");
        try {
            cm.first().waitFor(new Locator.WaitForOptions()
                    .setState(WaitForSelectorState.ATTACHED)
                    .setTimeout(20_000));
            setCodeMirrorValue(page, "#textarea-container .CodeMirror, .CodeMirror, .ace_editor", value);
            return;
        } catch (RuntimeException ignored) {
            // editor JS did not wrap the textarea
        }
        Locator textarea = page.locator("textarea#script, textarea[name='script'], #script");
        if (textarea.count() == 0) {
            throw new RuntimeException("HAC scripting editor missing (no CodeMirror, no #script) at " + page.url());
        }
        textarea.first().fill(value, new Locator.FillOptions().setForce(true).setTimeout(15_000));
    }

    private void setCodeMirrorValue(Page page, String cmSelector, String value) {
        Locator editor = page.locator(cmSelector).first();
        editor.waitFor(new Locator.WaitForOptions()
                .setState(WaitForSelectorState.ATTACHED)
                .setTimeout(45_000));
        Locator line = page.locator(cmSelector + " .CodeMirror-line, " + cmSelector + " .ace_content").first();
        if (line.count() > 0) {
            line.click();
        } else {
            editor.click(new Locator.ClickOptions().setForce(true));
        }
        page.keyboard().press("ControlOrMeta+A");
        page.keyboard().insertText(value);
    }

    private String safeTitle(Page page) {
        try {
            return page.title();
        } catch (Exception ex) {
            return "";
        }
    }

    private String visibleText(Page page, String selector) {
        Locator locator = page.locator(selector);
        if (locator.count() == 0) {
            return "";
        }
        try {
            return locator.first().innerText();
        } catch (Exception ex) {
            return "";
        }
    }

    private String trimSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
