package com.automationhub.orderoperations.process;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.util.List;
import java.util.Map;

@Getter
@Setter
@Builder
public class HacReturnProcessResponse {
    private boolean ok;
    private String env;
    private String hacUrl;
    private boolean commit;
    private String script;
    private String output;
    private String error;
    private List<HacReturnProcessAction> actions;
    private List<HacProcessCatalog> catalogs;
    private Map<String, Object> snapshot;
}
