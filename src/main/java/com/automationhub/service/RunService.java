package com.automationhub.service;

import com.automationhub.dto.*;
import com.automationhub.entity.Action;
import com.automationhub.entity.RunStep;
import com.automationhub.entity.SuiteAction;
import com.automationhub.entity.TestRun;
import com.automationhub.entity.TestSuite;
import com.automationhub.enums.RunStatus;
import com.automationhub.event.RunCreatedEvent;
import com.automationhub.execution.JsonParams;
import com.automationhub.repository.ActionRepository;
import com.automationhub.repository.RunStepRepository;
import com.automationhub.repository.SuiteActionRepository;
import com.automationhub.repository.TestRunRepository;
import com.automationhub.repository.TestSuiteRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional
public class RunService {

    private final TestRunRepository testRunRepository;
    private final RunStepRepository runStepRepository;
    private final TestSuiteRepository testSuiteRepository;
    private final SuiteActionRepository suiteActionRepository;
    private final ActionRepository actionRepository;
    private final ApplicationEventPublisher publisher;
    private final JsonParams jsonParams;

    public RunResponse createRun(RunRequest request, Authentication authentication) {
        TestRun run = getTestRun(request, authentication);
        TestRun savedRun = testRunRepository.save(run);
        savedRun.setRunId(String.format("RUN-%05d", savedRun.getId()));
        savedRun = testRunRepository.save(savedRun);

        List<SelectedActionRequest> selected = resolveActions(request);
        if (selected.isEmpty()) {
            throw new RuntimeException("No actions to execute. Provide actions or a valid suiteId/suiteCode.");
        }

        for (SelectedActionRequest action : selected) {
            Action catalog = resolveCatalogAction(action);
            RunStep step = new RunStep();
            step.setRunId(savedRun.getRunId());
            step.setActionId(catalog.getActionId());
            step.setActionCode(catalog.getActionCode());
            step.setActionName(StringUtils.hasText(action.getActionName())
                    ? action.getActionName()
                    : catalog.getActionName());
            step.setExecutionOrder(action.getExecutionOrder());
            step.setParameters(jsonParams.stringify(action.getParameters()));
            step.setStatus(RunStatus.QUEUED);
            RunStep savedStep = runStepRepository.save(step);
            savedStep.setRunStepId(String.format("RUN_STEP-%05d", savedStep.getId()));
            runStepRepository.save(savedStep);
        }

        publisher.publishEvent(new RunCreatedEvent(savedRun.getId()));
        return mapRun(savedRun);
    }

    private List<SelectedActionRequest> resolveActions(RunRequest request) {
        if (!CollectionUtils.isEmpty(request.getActions())) {
            return request.getActions();
        }
        if (!StringUtils.hasText(request.getSuiteId())) {
            return List.of();
        }
        TestSuite suite = testSuiteRepository.findBySuiteId(request.getSuiteId())
                .or(() -> testSuiteRepository.findBySuiteCode(request.getSuiteId()))
                .orElseThrow(() -> new RuntimeException("Suite not found: " + request.getSuiteId()));

        List<SuiteAction> mappings = suiteActionRepository.findBySuiteIdOrderByExecutionOrderAsc(suite.getSuiteId());
        List<SelectedActionRequest> actions = new ArrayList<>();
        for (SuiteAction mapping : mappings) {
            SelectedActionRequest selected = new SelectedActionRequest();
            selected.setActionId(mapping.getActionId());
            selected.setExecutionOrder(mapping.getExecutionOrder());
            Map<String, Object> params = jsonParams.parse(mapping.getParameters());
            selected.setParameters(params.isEmpty() ? null : params);
            actions.add(selected);
        }
        return actions;
    }

    private Action resolveCatalogAction(SelectedActionRequest request) {
        if (StringUtils.hasText(request.getActionId())) {
            return actionRepository.findByActionId(request.getActionId())
                    .orElseThrow(() -> new RuntimeException("Action not found: " + request.getActionId()));
        }
        if (StringUtils.hasText(request.getActionCode())) {
            return actionRepository.findByActionCode(request.getActionCode())
                    .orElseThrow(() -> new RuntimeException("Action code not found: " + request.getActionCode()));
        }
        throw new RuntimeException("Each selected action must include actionId or actionCode");
    }

    private static TestRun getTestRun(RunRequest request, Authentication authentication) {
        TestRun run = new TestRun();
        run.setSuiteId(request.getSuiteId());
        run.setRunMode(request.getRunMode());
        run.setEnvironment(request.getEnvironment());
        run.setTriggeredBy(resolveTriggeredBy(request, authentication));
        run.setStorefrontUsername(request.getStorefrontUsername());
        run.setStorefrontPassword(request.getStorefrontPassword());
        run.setHttpBasicUser(request.getHttpBasicUser());
        run.setHttpBasicPassword(request.getHttpBasicPassword());
        run.setHacUsername(request.getHacUsername());
        run.setHacPassword(request.getHacPassword());
        run.setBackofficeUsername(request.getBackofficeUsername());
        run.setBackofficePassword(request.getBackofficePassword());
        run.setCaptureScreenshots(!Boolean.FALSE.equals(request.getCaptureScreenshots()));
        run.setCaptureVideo(!Boolean.FALSE.equals(request.getCaptureVideo()));
        run.setCaptureLogs(!Boolean.FALSE.equals(request.getCaptureLogs()));
        run.setBcrsProductCount(com.automationhub.bcrs.BcrsPlpProductParser.clampCount(request.getBcrsProductCount()));
        run.setBcrsMpNumbers(request.getBcrsMpNumbers());
        run.setLocale(com.automationhub.bcrs.BcrsPlpProductParser.normalizeLocale(request.getLocale()));
        run.setCartOperations(request.getCartOperations());
        run.setCartAddQty(request.getCartAddQty());
        run.setCartIncreaseQty(request.getCartIncreaseQty());
        run.setCartDecreaseQty(request.getCartDecreaseQty());
        run.setCartCollection(request.getCartCollection());
        run.setCartPlaceOrder(request.getCartPlaceOrder());
        run.setStatus(RunStatus.QUEUED);
        run.setProgress(0);
        return run;
    }

    private static String resolveTriggeredBy(RunRequest request, Authentication authentication) {
        if (authentication != null && StringUtils.hasText(authentication.getName())) {
            return authentication.getName();
        }
        if (request != null && StringUtils.hasText(request.getTriggeredBy())) {
            return request.getTriggeredBy();
        }
        return "system";
    }

    @Transactional(readOnly = true)
    public List<RunResponse> getAllRuns() {
        List<TestRun> runs = testRunRepository.findAllByOrderByStartedAtDesc();
        if (runs.isEmpty()) {
            return List.of();
        }
        List<String> runIds = runs.stream().map(TestRun::getRunId).toList();
        Map<String, List<RunStep>> stepsByRun = runStepRepository.findByRunIdInOrderByExecutionOrderAsc(runIds)
                .stream()
                .collect(Collectors.groupingBy(RunStep::getRunId));
        return runs.stream()
                .map(run -> mapRun(run, stepsByRun.getOrDefault(run.getRunId(), List.of())))
                .toList();
    }

    @Transactional(readOnly = true)
    public RunResponse getRunById(String runId) {
        TestRun run = testRunRepository.findByRunId(runId)
                .orElseThrow(() -> new RuntimeException("Run not found"));
        return mapRun(run);
    }

    public RunResponse cancelRun(String runId) {
        TestRun run = testRunRepository.findByRunId(runId)
                .orElseThrow(() -> new RuntimeException("Run not found"));

        if (run.getStatus() == RunStatus.PASSED || run.getStatus() == RunStatus.FAILED) {
            throw new RuntimeException("Completed run cannot be cancelled");
        }

        run.setStatus(RunStatus.CANCELLED);
        run.setFinishedAt(java.time.LocalDateTime.now());
        run.setProgress(0);
        testRunRepository.save(run);

        List<RunStep> steps = runStepRepository.findByRunIdOrderByExecutionOrderAsc(runId);
        for (RunStep step : steps) {
            if (step.getStatus() == RunStatus.QUEUED || step.getStatus() == RunStatus.RUNNING) {
                step.setStatus(RunStatus.CANCELLED);
                runStepRepository.save(step);
            }
        }
        return mapRun(run);
    }

    public DeleteRunsResponse deleteRuns(java.util.Collection<String> runIds) {
        java.util.List<String> deleted = new java.util.ArrayList<>();
        java.util.List<String> skipped = new java.util.ArrayList<>();
        if (runIds == null || runIds.isEmpty()) {
            return DeleteRunsResponse.builder().deleted(deleted).skipped(skipped).build();
        }
        for (String runId : runIds) {
            if (!StringUtils.hasText(runId) || !runId.startsWith("RUN-")) {
                skipped.add(runId);
                continue;
            }
            TestRun run = testRunRepository.findByRunId(runId).orElse(null);
            if (run == null) {
                skipped.add(runId);
                continue;
            }
            runStepRepository.deleteByRunId(run.getRunId());
            testRunRepository.delete(run);
            deleteRunArtifacts(run.getRunId());
            deleted.add(run.getRunId());
        }
        return DeleteRunsResponse.builder().deleted(deleted).skipped(skipped).build();
    }

    private void deleteRunArtifacts(String runId) {
        java.util.List<java.nio.file.Path> dirs = java.util.List.of(
                java.nio.file.Paths.get("artifacts", "screenshots", runId),
                java.nio.file.Paths.get("artifacts", "videos", runId),
                java.nio.file.Paths.get("artifacts", "logs", runId)
        );
        for (java.nio.file.Path dir : dirs) {
            try {
                if (!java.nio.file.Files.exists(dir)) {
                    continue;
                }
                try (var walk = java.nio.file.Files.walk(dir)) {
                    walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                        try {
                            java.nio.file.Files.deleteIfExists(path);
                        } catch (Exception ignored) {
                            // best-effort cleanup
                        }
                    });
                }
            } catch (Exception ignored) {
                // best-effort cleanup
            }
        }
    }

    @Transactional(readOnly = true)
    public List<RunStepResponse> getRunSteps(String runId) {
        return runStepRepository.findByRunIdOrderByExecutionOrderAsc(runId)
                .stream()
                .map(this::mapStep)
                .toList();
    }

    private RunResponse mapRun(TestRun run) {
        return mapRun(run, runStepRepository.findByRunIdOrderByExecutionOrderAsc(run.getRunId()));
    }

    private RunResponse mapRun(TestRun run, List<RunStep> steps) {
        List<RunStepResponse> stepResponses = steps.stream().map(this::mapStep).toList();

        return RunResponse.builder()
                .runId(run.getRunId())
                .suiteId(run.getSuiteId())
                .runMode(run.getRunMode())
                .status(run.getStatus())
                .progress(run.getProgress())
                .environment(run.getEnvironment())
                .triggeredBy(run.getTriggeredBy())
                .startedAt(run.getStartedAt())
                .finishedAt(run.getFinishedAt())
                .steps(stepResponses)
                .build();
    }

    private RunStepResponse mapStep(RunStep step) {
        return RunStepResponse.builder()
                .runStepId(step.getRunStepId())
                .actionId(step.getActionId())
                .actionCode(step.getActionCode())
                .actionName(step.getActionName())
                .executionOrder(step.getExecutionOrder())
                .status(step.getStatus())
                .screenshotPath(step.getScreenshotPath())
                .videoPath(step.getVideoPath())
                .logs(step.getLogs())
                .durationMs(step.getDurationMs())
                .parameters(step.getParameters())
                .build();
    }
}
