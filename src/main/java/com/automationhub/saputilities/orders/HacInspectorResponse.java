package com.automationhub.saputilities.orders;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.util.Map;

@Getter
@Setter
@Builder
public class HacInspectorResponse {
    private boolean ok;
    private String env;
    private String hacUrl;
    private String output;
    private String script;
    private String error;
    private Map<String, Object> snapshot;
}
