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
public class TrexGraphqlResponse {
    private boolean ok;
    private String trexTarget;
    private String url;
    private int status;
    private String requestBody;
    private String responseBody;
    private String error;
}
