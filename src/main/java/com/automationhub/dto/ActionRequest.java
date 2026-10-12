package com.automationhub.dto;

import com.automationhub.enums.ExecutionType;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ActionRequest {

    private String actionCode;

    private String actionName;

    private ExecutionType executionType;
}