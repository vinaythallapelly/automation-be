package com.automationhub.dto.trex;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class TrexGraphqlRequest {
    private String trexTarget;
    private String apiKey;
    private String query;
    private String body;
}
