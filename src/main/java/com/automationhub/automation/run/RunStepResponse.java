package com.automationhub.automation.run;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Builder
public class RunStepResponse {

    private String runStepId;

    private String actionId;

    private String actionCode;

    private String actionName;

    private String parameters;

    private Integer executionOrder;

    private RunStatus status;

    private String screenshotPath;

    private String videoPath;

    private String logs;

    private Long durationMs;
}