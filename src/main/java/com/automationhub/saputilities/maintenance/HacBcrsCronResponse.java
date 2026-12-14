package com.automationhub.saputilities.maintenance;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class HacBcrsCronResponse {
    private boolean ok;
    private String env;
    private String hacUrl;
    private String action;
    private boolean commit;
    private String cronJobCode;
    private String cronExpression;
    private String impex;
    private String script;
    private String output;
    private String error;
}
