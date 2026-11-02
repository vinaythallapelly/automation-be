package com.automationhub.dto.trex;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.LinkedHashMap;
import java.util.Map;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class TrexGraphqlResponse {
    private boolean ok;
    private String trexTarget;
    private String method;
    private String url;
    private int status;
    private Map<String, String> requestHeaders = new LinkedHashMap<>();
    private String requestBody;
    private String curl;
    private String responseBody;
    private String error;
}
