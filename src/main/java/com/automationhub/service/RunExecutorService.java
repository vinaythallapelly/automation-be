package com.automationhub.service;

import com.automationhub.config.UatProperties;
import com.automationhub.entity.Action;
import com.automationhub.entity.RunStep;
import com.automationhub.entity.TestRun;
import com.automationhub.enums.RunStatus;
import com.automationhub.execution.ActionExecutionContext;
import com.automationhub.execution.ActionExecutor;
import com.automationhub.execution.ActionExecutorRegistry;
import com.automationhub.execution.JsonParams;
import com.automationhub.playwright.browser.BrowserFactory;
import com.automationhub.playwright.browser.ContextFactory;
import com.automationhub.playwright.session.RunSession;
import com.automationhub.playwright.session.RunSessionManager;
import com.automationhub.repository.ActionRepository;
import com.automationhub.repository.RunStepRepository;
import com.automationhub.repository.TestRunRepository;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Video;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class RunExecutorService {

    private static final Logger LOG = LoggerFactory.getLogger(RunExecutorService.class);

    private final TestRunRepository testRunRepository;
    private final RunStepRepository runStepRepository;
    private final ActionRepository actionRepository;
    private final ActionExecutorRegistry actionExecutorRegistry;
    private final JsonParams jsonParams;
    private final RunSessionManager runSessionManager;
    private final BrowserFactory browserFactory;
    private final ContextFactory contextFactory;
    private final UatProperties uatProperties;

    public void execute(Long runDbId) {
        LOG.info("Executing run dbId={}", runDbId);
        TestRun run = testRunRepository.findById(runDbId)
                .orElseThrow(() -> new RuntimeException("Run not found"));
        List<RunStep> steps = runStepRepository.findByRunIdOrderByExecutionOrderAsc(run.getRunId());
        RunSession session = createRunSession(run);
        runSessionManager.addSession(run.getRunId(), session);

        try {
            run.setStatus(RunStatus.RUNNING);
            run.setStartedAt(LocalDateTime.now());
            run.setProgress(5);
            testRunRepository.save(run);
            session.getRuntimeData().put(
                    "bcrsProductCount",
                    com.automationhub.bcrs.BcrsPlpProductParser.clampCount(run.getBcrsProductCount()));
            session.getRuntimeData().put(
                    "locale",
                    com.automationhub.bcrs.BcrsPlpProductParser.normalizeLocale(run.getLocale()));
            if (run.getBcrsMpNumbers() != null && !run.getBcrsMpNumbers().isBlank()) {
                session.getRuntimeData().put("bcrsMpNumbers", run.getBcrsMpNumbers());
            }
            if (run.getCartOperations() != null) {
                session.getRuntimeData().put("cartOperations", run.getCartOperations());
            }
            if (run.getCartCollection() != null) {
                session.getRuntimeData().put("cartCollection", run.getCartCollection());
            }

            int totalSteps = Math.max(steps.size(), 1);
            int completedSteps = 0;
            boolean skipRemaining = false;

            for (RunStep step : steps) {
                if (skipRemaining) {
                    step.setStatus(RunStatus.CANCELLED);
                    step.setLogs("Cancelled after a previous step failed");
                    step.setFinishedAt(LocalDateTime.now());
                    runStepRepository.save(step);
                } else {
                    try {
                        executeStep(run, step, session);
                    } catch (Exception stepEx) {
                        LOG.error("Step {} ({}) failed: {}", step.getRunStepId(), step.getActionCode(), stepEx.getMessage());
                        if (step.getStatus() == RunStatus.RUNNING || step.getStatus() == RunStatus.QUEUED) {
                            step.setStatus(RunStatus.FAILED);
                            step.setLogs(stepEx.getMessage());
                            step.setFinishedAt(LocalDateTime.now());
                            runStepRepository.save(step);
                        }
                    }
                    if (step.getStatus() == RunStatus.FAILED) {
                        skipRemaining = true;
                    }
                }
                completedSteps++;
                run.setProgress((completedSteps * 100) / totalSteps);
                testRunRepository.save(run);
            }

            boolean hasFailure = runStepRepository.findByRunIdOrderByExecutionOrderAsc(run.getRunId())
                    .stream()
                    .anyMatch(step -> step.getStatus() == RunStatus.FAILED);

            run.setStatus(hasFailure ? RunStatus.FAILED : RunStatus.PASSED);
            run.setFinishedAt(LocalDateTime.now());
            run.setProgress(100);
            testRunRepository.save(run);
        } catch (Exception ex) {
            LOG.error("Run {} failed: {}", run.getRunId(), ex.getMessage(), ex);
            run.setStatus(RunStatus.FAILED);
            run.setFinishedAt(LocalDateTime.now());
            testRunRepository.save(run);
        } finally {
            closeRunSession(session);
            runSessionManager.removeSession(run.getRunId());
        }
    }

    private RunSession createRunSession(TestRun run) {
        RunSession session = new RunSession();
        session.setRunId(run.getRunId());
        Playwright playwright = browserFactory.createPlaywright();
        session.setPlaywright(playwright);
        Browser browser = browserFactory.launchBrowser(
                playwright,
                uatProperties.isPlaywrightHeadless(),
                uatProperties.getPlaywrightSlowMo());
        session.setBrowser(browser);
        BrowserContext context = contextFactory.createContext(browser, run);
        session.setContext(context);
        return session;
    }

    private void executeStep(TestRun run, RunStep step, RunSession session) {
        Action action = actionRepository.findByActionId(step.getActionId())
                .orElseThrow(() -> new RuntimeException("Action not found for step: " + step.getActionId()));

        String actionCode = step.getActionCode() != null ? step.getActionCode() : action.getActionCode();
        ActionExecutor executor = actionExecutorRegistry.find(actionCode)
                .orElse(null);

        if (executor == null) {
            step.setStatus(RunStatus.FAILED);
            step.setLogs("No action executor found for actionCode=" + actionCode);
            step.setFinishedAt(LocalDateTime.now());
            runStepRepository.save(step);
            return;
        }

        Map<String, Object> parameters = new LinkedHashMap<>(jsonParams.parse(step.getParameters()));
        ActionExecutionContext context = ActionExecutionContext.builder()
                .run(run)
                .step(step)
                .session(session)
                .action(action)
                .parameters(parameters)
                .build();

        executor.execute(context);
    }

    private void closeRunSession(RunSession session) {
        try {
            savePageVideos(session);
            if (session.getContext() != null) {
                session.getContext().close();
            }
            if (session.getBrowser() != null) {
                session.getBrowser().close();
            }
            if (session.getPlaywright() != null) {
                session.getPlaywright().close();
            }
        } catch (Exception ex) {
            LOG.error("Exception occurred closing run session {}", ex.getMessage());
        }
    }

    private void savePageVideos(RunSession session) {
        Path videoDir = Paths.get("artifacts/videos/" + session.getRunId());
        try {
            Files.createDirectories(videoDir);
        } catch (Exception ex) {
            LOG.warn("Could not create video directory {}: {}", videoDir, ex.getMessage());
        }
        session.getPages().forEach((pageKey, page) -> {
            if (page == null) {
                return;
            }
            try {
                Video video = page.video();
                if (!page.isClosed()) {
                    page.close();
                }
                if (video != null) {
                    Path dest = videoDir.resolve(pageKey + ".webm");
                    video.saveAs(dest);
                    LOG.info("Saved video {}", dest.toAbsolutePath());
                }
            } catch (Exception ex) {
                LOG.warn("Could not save video for page {}: {}", pageKey, ex.getMessage());
            }
        });
        session.getPages().clear();
    }
}
