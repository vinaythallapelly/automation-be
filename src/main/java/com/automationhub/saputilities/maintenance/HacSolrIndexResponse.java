package com.automationhub.saputilities.maintenance;

import lombok.Builder;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@Builder
public class HacSolrIndexResponse {
    private boolean ok;
    private String env;
    private String hacUrl;
    private String mode;
    private String output;
    private String error;
    @Builder.Default
    private List<Map<String, Object>> jobs = new ArrayList<>();
}
