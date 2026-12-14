package com.automationhub.playwright.executor;

import com.automationhub.automation.run.RunStep;
import com.automationhub.automation.run.TestRun;
import com.automationhub.automation.run.RunStatus;
import com.automationhub.playwright.actions.storefront.StorefrontActions;
import com.automationhub.playwright.session.RunSession;
import com.automationhub.playwright.util.LogUtil;
import com.automationhub.playwright.util.ScreenshotUtil;
import com.automationhub.playwright.util.WaitUtil;
import com.automationhub.automation.run.RunStepRepository;
import com.microsoft.playwright.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class PlaywrightExecutionService {

    private final StorefrontActions storefrontActions;

    private final ScreenshotUtil screenshotUtil;

    private final WaitUtil waitUtil;

    private final LogUtil logUtil;

    private final RunStepRepository runStepRepository;

    /**
     * =========================================
     * OPEN STOREFRONT
     * =========================================
     */
    public void openStorefront(TestRun run, RunStep step, RunSession session, String storefrontUrl) {

        try {

            /**
             * STEP START
             */
            markStepRunning(step);

            /**
             * CREATE PAGE
             */
            Page storefrontPage = createStorefrontPage(session);

            /**
             * ENABLE LOGGING
             */
            enableLogsIfRequired(run, storefrontPage);

            /**
             * OPEN URL
             */
            openStorefrontPage(storefrontPage, storefrontUrl);

            /**
             * WAIT FOR LOAD
             */
            waitForPageLoad(storefrontPage);

            /**
             * SCREENSHOT
             */
            captureScreenshotIfRequired(run, step, storefrontPage);

            /**
             * VIDEO
             */
            updateVideoPathIfRequired(run, step);

            /**
             * SUCCESS
             */
            markStepPassed(step, "Storefront opened successfully");

        } catch (Exception ex) {

            markStepFailed(step, ex);

            throw new RuntimeException(ex);
        }
    }

    /**
     * =========================================
     * CREATE STOREFRONT PAGE
     * =========================================
     */
    private Page createStorefrontPage(RunSession session) {

        /**
         * Reuse existing page if already opened
         */
        if (session.getPages().containsKey("storefront")) {

            Page existingPage = session.getPages().get("storefront");

            session.setActivePageKey("storefront");

            return existingPage;
        }

        /**
         * Create new page
         */
        Page page = session.getContext().newPage();

        page.setDefaultTimeout(15_000);

        page.setDefaultNavigationTimeout(30_000);

        /**
         * Save page into session
         */
        session.getPages().put("storefront", page);

        /**
         * Active page
         */
        session.setActivePageKey("storefront");

        return page;
    }

    /**
     * =========================================
     * ENABLE LOGS
     * =========================================
     */
    private void enableLogsIfRequired(TestRun run, Page page) {

        if (!run.isCaptureLogs()) {

            return;
        }

        logUtil.enableConsoleLogs(page);

        logUtil.enablePageErrors(page);
    }

    /**
     * =========================================
     * OPEN PAGE
     * =========================================
     */
    private void openStorefrontPage(Page page, String storefrontUrl) {

        storefrontActions.openStorefront(page, storefrontUrl);
    }

    /**
     * =========================================
     * WAIT FOR LOAD
     * =========================================
     */
    private void waitForPageLoad(Page page) {

        waitUtil.waitForPageLoad(page);

        waitUtil.waitSeconds(5);
    }

    /**
     * =========================================
     * CAPTURE SCREENSHOT
     * =========================================
     */
    private void captureScreenshotIfRequired(TestRun run, RunStep step, Page page) {

        if (!run.isCaptureScreenshots()) return;

        String screenshotPath = screenshotUtil.captureFullPageScreenshot(page, run.getRunId(), step.getRunStepId());

        step.setScreenshotPath(screenshotPath);

        runStepRepository.save(step);
    }

    /**
     * =========================================
     * VIDEO PATH
     * =========================================
     */
    private void updateVideoPathIfRequired(TestRun run, RunStep step) {

        if (!run.isCaptureVideo()) {

            return;
        }

        /**
         * Actual video generated when:
         * context.close()
         */
        String videoPath = "artifacts/videos/" + run.getRunId();

        step.setVideoPath(videoPath);

        runStepRepository.save(step);
    }

    /**
     * =========================================
     * STEP RUNNING
     * =========================================
     */
    private void markStepRunning(RunStep step) {

        step.setStatus(RunStatus.RUNNING);

        step.setStartedAt(LocalDateTime.now());

        runStepRepository.save(step);
    }

    /**
     * =========================================
     * STEP PASSED
     * =========================================
     */
    private void markStepPassed(RunStep step, String logs) {

        step.setStatus(RunStatus.PASSED);

        step.setFinishedAt(LocalDateTime.now());

        step.setLogs(logs);

        runStepRepository.save(step);
    }

    /**
     * =========================================
     * STEP FAILED
     * =========================================
     */
    private void markStepFailed(RunStep step, Exception ex) {

        step.setStatus(RunStatus.FAILED);

        step.setFinishedAt(LocalDateTime.now());

        step.setLogs(ex.getMessage());

        runStepRepository.save(step);
    }

    /**
     * =========================================
     * GET ACTIVE PAGE
     * =========================================
     */
    public Page getActivePage(RunSession session) {

        return session.getPages().get(session.getActivePageKey());
    }

    /**
     * =========================================
     * SWITCH ACTIVE PAGE
     * =========================================
     */
    public void switchPage(RunSession session, String pageKey) {

        if (!session.getPages().containsKey(pageKey)) {

            throw new RuntimeException("Page not found: " + pageKey);
        }

        session.setActivePageKey(pageKey);

        Page page = session.getPages().get(pageKey);

        page.bringToFront();
    }

    /**
     * =========================================
     * REFRESH ACTIVE PAGE
     * =========================================
     */
    public void refreshActivePage(RunSession session) {

        Page page = getActivePage(session);

        page.reload();

        waitForPageLoad(page);
    }

    /**
     * =========================================
     * CREATE NEW TAB
     * =========================================
     */
    public Page createNewTab(RunSession session, String pageKey) {

        Page page = session.getContext().newPage();

        session.getPages().put(pageKey, page);

        session.setActivePageKey(pageKey);

        return page;
    }
}