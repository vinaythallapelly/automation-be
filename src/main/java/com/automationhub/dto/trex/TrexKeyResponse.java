package com.automationhub.dto.trex;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class TrexKeyResponse {
    private boolean ok;
    private String trexTarget;
    private String graphqlUrl;
    private String hacEnv;
    private String hacUrl;
    private String apiKey;
    private String output;
    private String error;
}
