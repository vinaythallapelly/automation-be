package com.automationhub.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class EnvironmentUpdateRequest {
    /** Slug used in the header dropdown and OCC {@code env} (create only). */
    private String id;
    private String name;
    private String description;
    private String baseUrl;
    private String hacUrl;
    private String backofficeUrl;
    private String commerceUrl;
}
