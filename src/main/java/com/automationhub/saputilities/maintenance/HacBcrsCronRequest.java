package com.automationhub.saputilities.maintenance;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class HacBcrsCronRequest {
    private String env;
    private String hacUrl;
    private String hacUsername;
    private String hacPassword;
    private String action = "STATUS";
    private String impex = "";
    private String cronExpression = "0 0/5 * * * ?";
    private String cronJobCode = "hubBcrsFieldsCronJob";
    private String jobCode = "hubBcrsFieldsJob";
    private String impexScriptCode = "hubBcrsFieldsImpex";
    private String jobScriptCode = "hubBcrsFieldsJobScript";
    private String sessionUser = "admin";
    private boolean active = true;
    private boolean headless;
    private int timeoutSeconds = 120;
}
