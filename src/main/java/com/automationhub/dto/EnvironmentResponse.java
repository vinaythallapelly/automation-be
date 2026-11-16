package com.automationhub.dto;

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
public class EnvironmentResponse {

    private String id;
    private String name;
    private String slug;
    private String baseUrl;
    private String hacUrl;
    private String backofficeUrl;
    private String commerceUrl;
    private String status;
    private String description;
    private boolean active;
    private boolean wechatEnabled;
    /** True when this row was added from the Environments page, not application.properties. */
    private boolean custom;
}
