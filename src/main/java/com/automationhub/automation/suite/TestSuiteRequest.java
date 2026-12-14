package com.automationhub.automation.suite;

import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
public class TestSuiteRequest {

    private String suiteCode;

    private String suiteName;

    private Boolean active;

    private List<SuiteActionRequest> actions;
}