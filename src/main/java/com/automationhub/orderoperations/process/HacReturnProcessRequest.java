package com.automationhub.orderoperations.process;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class HacReturnProcessRequest {
    private String env;
    private String hacUrl;
    private String hacUsername;
    private String hacPassword;
    private String orderCode;
    private String processCode;
    private String actionId;
    private Integer maxResults;
    private boolean headless;
}
