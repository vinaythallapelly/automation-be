package com.automationhub.dto.trex;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class TrexKeyRequest {
    private String trexTarget;
    private String env;
    private String hacUrl;
    private String hacUsername;
    private String hacPassword;
    private boolean headless = true;
}
