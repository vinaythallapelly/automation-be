package com.automationhub.controller;

import com.automationhub.dto.DeleteRunsRequest;
import com.automationhub.dto.DeleteRunsResponse;
import com.automationhub.dto.RunRequest;
import com.automationhub.dto.RunResponse;
import com.automationhub.dto.RunStepResponse;
import com.automationhub.service.RunService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/runs")
@RequiredArgsConstructor
public class RunController {

    private final RunService service;

    /**
     * EXECUTE RUN
     */
    @PostMapping
    public RunResponse executeRun(
            @RequestBody RunRequest request,
            Authentication authentication) {

        return service.createRun(
                request,
                authentication
        );
    }

    /**
     * GET ALL RUNS
     */
    @GetMapping
    public List<RunResponse> getAllRuns() {

        return service.getAllRuns();
    }

    @PostMapping("/delete")
    public DeleteRunsResponse deleteRuns(@RequestBody DeleteRunsRequest request) {
        return service.deleteRuns(request == null ? null : request.getRunIds());
    }

    /**
     * GET RUN DETAILS
     */
    @GetMapping("/{runId}")
    public RunResponse getRunById(
            @PathVariable String runId) {

        return service.getRunById(runId);
    }

    /**
     * GET RUN STEPS
     */
    @GetMapping("/{runId}/steps")
    public List<RunStepResponse> getRunSteps(
            @PathVariable String runId) {

        return service.getRunSteps(runId);
    }

    /**
     * CANCEL RUN
     */
    @PutMapping("/{runId}/cancel")
    public RunResponse cancelRun(
            @PathVariable String runId) {

        return service.cancelRun(runId);
    }
}