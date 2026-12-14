package com.automationhub.saputilities.promotions;

import com.automationhub.saputilities.files.HacFilePayload;

import lombok.Builder;
import lombok.Getter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Builder
public class HacPromoNotifyResponse {
    private boolean ok;
    private String env;
    private String hacUrl;
    private boolean dryRun;
    private boolean commit;
    private String testerEmail;
    private String orderCode;
    private List<String> emails;
    private List<String> documents;
    private String script;
    private String output;
    private String error;
    @Builder.Default
    private List<HacFilePayload> files = new ArrayList<>();
}
