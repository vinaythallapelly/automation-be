package com.automationhub.automation.suite;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Builder
public class TestSuiteResponse {

    private String suiteId;

    private String suiteCode;

    private String suiteName;

    private Boolean active;

    private Integer sortOrder;
}