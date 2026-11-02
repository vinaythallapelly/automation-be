package com.automationhub.dto.trex;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashMap;
import java.util.Map;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class TrexGraphqlRequest {
    private String trexTarget;
    private String apiKey;
    private String query;
    private String body;
    private Map<String, Object> parameters = new LinkedHashMap<>();
    private String env;
    private String hacUrl;
    private boolean headless = true;
}
