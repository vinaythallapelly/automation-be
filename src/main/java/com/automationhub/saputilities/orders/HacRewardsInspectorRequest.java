package com.automationhub.saputilities.orders;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class HacRewardsInspectorRequest {
    private String env;
    private String hacUrl;
    private String hacUsername;
    private String hacPassword;
    /** Email, CIAM uid, or card number if the dedicated fields are empty. */
    private String lookup;
    private String email;
    private String ciamUid;
    private String cardNumber;
    private boolean headless;
}
