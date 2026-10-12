package com.automationhub.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class SuiteActionRequest {

    private String actionId;

    private String actionCode;

    private Integer executionOrder;

    private java.util.Map<String, Object> parameters;
}