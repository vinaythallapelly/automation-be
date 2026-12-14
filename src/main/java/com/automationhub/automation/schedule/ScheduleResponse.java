package com.automationhub.automation.schedule;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@Builder
public class ScheduleResponse {

    private String jobId;
    private String name;
    private String suiteId;
    private String suiteName;
    private String jobKind;
    private String environment;
    private String cronExpression;
    private boolean active;
    private boolean builtIn;
    private Integer maxPerRun;
    private String lastResult;
    private LocalDateTime lastRunAt;
    private LocalDateTime nextRunAt;
    private LocalDateTime createdAt;
}
