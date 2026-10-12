package com.automationhub.dto.catalog;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashMap;
import java.util.Map;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class CatalogRequest {
    private String id;
    private String folder;
    private String name;
    private String method = "GET";
    private String path;
    private String url;
    private Map<String, String> headers = new LinkedHashMap<>();
    private String body;
    private String description;
    private Integer expectedStatus = 200;
}
