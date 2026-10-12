package com.automationhub.dto;

import com.automationhub.enums.ExecutionType;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Builder
public class ActionResponse {

    private String id;

    private String actionCode;

    private String actionName;

    private ExecutionType executionType;
}