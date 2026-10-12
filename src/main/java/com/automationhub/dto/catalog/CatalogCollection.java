package com.automationhub.dto.catalog;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class CatalogCollection {
    private String id;
    private String name;
    private String description;
    private String baseUrl;
    private String kind = "proxy";
    private String environmentId;
    private List<CatalogRequest> requests = new ArrayList<>();
}
