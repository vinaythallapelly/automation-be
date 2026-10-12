package com.automationhub.dto;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Builder
public class SystemSettingsResponse {

    private boolean playwrightHeadless;
    private int playwrightSlowMo;
    private int playwrightEvidencePauseMs;
    private String storefrontBaseUrl;
    private String hacUrl;
}
