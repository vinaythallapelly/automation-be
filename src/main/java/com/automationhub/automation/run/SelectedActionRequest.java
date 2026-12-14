package com.automationhub.automation.run;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class SelectedActionRequest {

    private String actionId;

    private String actionCode;

    private String actionName;

    private Integer executionOrder;

    private java.util.Map<String, Object> parameters;
}