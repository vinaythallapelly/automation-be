package com.automationhub.saputilities.email;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

@Getter
@Builder
public class HacEmailResponse {
    private boolean ok;
    private String env;
    private String hacUrl;
    private boolean dryRun;
    private boolean commit;
    private List<String> emails;
    private String script;
    private String output;
    private String error;
}
