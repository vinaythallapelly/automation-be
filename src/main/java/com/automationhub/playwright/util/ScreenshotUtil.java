package com.automationhub.playwright.util;

import com.microsoft.playwright.Page;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

@Component
public class ScreenshotUtil {

    private static final Logger LOG = LoggerFactory.getLogger(ScreenshotUtil.class);

    public String captureFullPageScreenshot(Page page, String runId, String runStepId) {
        return capture(page, runId, runStepId, false);
    }

    public String capture(Page page, String runId, String runStepId, boolean fullPage) {
        return captureNamed(page, runId, runStepId, fullPage);
    }

    public String captureNamed(Page page, String runId, String fileId, boolean fullPage) {
        if (page == null || page.isClosed() || !StringUtils.hasText(runId) || !StringUtils.hasText(fileId)) {
            return null;
        }
        String safe = fileId.replaceAll("[^A-Za-z0-9._-]", "_");
        String relative = "artifacts/screenshots/" + runId + "/" + safe + ".png";
        Path dest = Paths.get(relative);
        try {
            Files.createDirectories(dest.getParent());
            page.screenshot(new Page.ScreenshotOptions()
                    .setPath(dest)
                    .setFullPage(fullPage));
            LOG.info("Saved screenshot {}", dest.toAbsolutePath());
            return relative;
        } catch (Exception ex) {
            LOG.warn("Screenshot failed for {}: {}", fileId, ex.getMessage());
            return null;
        }
    }
}
