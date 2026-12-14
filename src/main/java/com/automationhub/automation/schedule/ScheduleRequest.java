package com.automationhub.automation.schedule;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ScheduleRequest {

    private String name;
    private String suiteId;
    private String jobKind;
    private String environment;
    private String cronExpression;
    private Boolean active;
    private Integer maxPerRun;
}
