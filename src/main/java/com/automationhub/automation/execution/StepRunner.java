package com.automationhub.automation.execution;

import com.automationhub.config.UatProperties;
import com.automationhub.automation.run.RunStep;
import com.automationhub.automation.run.RunStatus;
import com.automationhub.playwright.session.RunSession;
import com.automationhub.playwright.util.ScreenshotUtil;
import com.automationhub.playwright.util.WaitUtil;
import com.automationhub.automation.run.RunStepRepository;
import com.microsoft.playwright.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDateTime;

@Component
@RequiredArgsConstructor
public class StepRunner {

    private final RunStepRepository runStepRepository;
    private final ScreenshotUtil screenshotUtil;
    private final WaitUtil waitUtil;
    private final UatProperties uatProperties;

    public void runUi(ActionExecutionContext ctx, String pageKey, StepBody body) {
        RunStep step = ctx.getStep();
        markRunning(step);
        try {
            Page page = getOrCreatePage(ctx.getSession(), pageKey);
            page.setDefaultTimeout(20_000);
            page.setDefaultNavigationTimeout(45_000);
            String logs = body.run(page);
            captureEvidence(ctx, page, pageKey, false);
            markFinished(step, RunStatus.PASSED, logs == null ? "OK" : logs);
        } catch (SkipStepException skip) {
            captureFailureScreenshot(ctx, pageKey);
            markFinished(step, RunStatus.CANCELLED, skip.getMessage());
        } catch (Exception ex) {
            captureFailureScreenshot(ctx, pageKey);
            markFinished(step, RunStatus.FAILED, ex.getMessage());
            throw new RuntimeException(ex);
        }
    }

    public void runApi(ActionExecutionContext ctx, ApiBody body) {
        RunStep step = ctx.getStep();
        markRunning(step);
        try {
            String logs = body.run();
            markFinished(step, RunStatus.PASSED, logs == null ? "OK" : logs);
        } catch (SkipStepException skip) {
            markFinished(step, RunStatus.CANCELLED, skip.getMessage());
        } catch (Exception ex) {
            markFinished(step, RunStatus.FAILED, ex.getMessage());
            throw new RuntimeException(ex);
        }
    }

    public void skip(ActionExecutionContext ctx, String reason) {
        markRunning(ctx.getStep());
            markFinished(ctx.getStep(), RunStatus.CANCELLED, reason);
    }

    public Page getOrCreatePage(RunSession session, String pageKey) {
        Page existing = session.getPages().get(pageKey);
        if (existing != null) {
            session.setActivePageKey(pageKey);
            existing.bringToFront();
            return existing;
        }
        Page page = session.getContext().newPage();
        page.setDefaultTimeout(20_000);
        page.setDefaultNavigationTimeout(45_000);
        session.getPages().put(pageKey, page);
        session.setActivePageKey(pageKey);
        return page;
    }

    public Page activePage(RunSession session) {
        if (session.getActivePageKey() == null) {
            throw new RuntimeException("No active Playwright page in this run session");
        }
        Page page = session.getPages().get(session.getActivePageKey());
        if (page == null) {
            throw new RuntimeException("Active page not found: " + session.getActivePageKey());
        }
        return page;
    }

    private void captureEvidence(ActionExecutionContext ctx, Page page, String pageKey, boolean failure) {
        waitUtil.waitForSettled(page, failure ? 3_000 : 10_000);
        waitUtil.waitMillis(failure ? 500 : Math.max(2_000, uatProperties.getPlaywrightEvidencePauseMs()));
        String screenshot = screenshotUtil.capture(
                page, ctx.getRun().getRunId(), ctx.getStep().getRunStepId(), false);
        if (screenshot != null && !StringUtils.hasText(ctx.getStep().getScreenshotPath())) {
            ctx.getStep().setScreenshotPath(screenshot);
        }
        ctx.getStep().setVideoPath(videoPathFor(ctx.getRun().getRunId(), pageKey));
        runStepRepository.save(ctx.getStep());
    }

    private void captureFailureScreenshot(ActionExecutionContext ctx, String pageKey) {
        try {
            Page page = ctx.getSession().getPages().get(ctx.getSession().getActivePageKey());
            if (page == null) {
                page = ctx.getSession().getPages().get(pageKey);
            }
            if (page != null) {
                captureEvidence(ctx, page, pageKey, true);
            }
        } catch (Exception ignored) {
            // never mask the original failure
        }
    }

    static String videoPathFor(String runId, String pageKey) {
        return "artifacts/videos/" + runId + "/" + pageKey + ".webm";
    }

    private void markRunning(RunStep step) {
        step.setStatus(RunStatus.RUNNING);
        step.setStartedAt(LocalDateTime.now());
        runStepRepository.save(step);
    }

    private void markFinished(RunStep step, RunStatus status, String logs) {
        step.setStatus(status);
        step.setFinishedAt(LocalDateTime.now());
        step.setLogs(logs);
        if (step.getStartedAt() != null) {
            step.setDurationMs(Duration.between(step.getStartedAt(), step.getFinishedAt()).toMillis());
        }
        runStepRepository.save(step);
    }

    @FunctionalInterface
    public interface StepBody {
        String run(Page page) throws Exception;
    }

    @FunctionalInterface
    public interface ApiBody {
        String run() throws Exception;
    }
}
