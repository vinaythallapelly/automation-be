package com.automationhub.dto;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Builder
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
}
