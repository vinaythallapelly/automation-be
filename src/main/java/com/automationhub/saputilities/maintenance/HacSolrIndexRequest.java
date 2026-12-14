package com.automationhub.saputilities.maintenance;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class HacSolrIndexRequest {
    private String env;
    private String hacUrl;
    private String hacUsername;
    private String hacPassword;
    private boolean headless = true;
    /** RUN | STATUS */
    private String mode = "RUN";
    /** Default: cag_promotions-full-cronjob, full-cagIndex-cronJob */
    private List<String> cronJobCodes = new ArrayList<>();
    private boolean wait = true;
    private Integer waitSeconds = 300;
    private Integer pollMs = 5000;
    private Integer timeoutSeconds = 420;
}
