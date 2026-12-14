package com.automationhub.automation.run;

import com.automationhub.enums.Environment;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
@Builder
public class RunResponse {

    private String runId;

    private String suiteId;

    private String runMode;

    private RunStatus status;

    private Integer progress;

    private Environment environment;

    private String triggeredBy;

    private LocalDateTime startedAt;

    private LocalDateTime finishedAt;

    private List<RunStepResponse> steps;
}