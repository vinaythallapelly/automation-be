package com.automationhub.saputilities.email;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class HacEmailRequest {
    private String env;
    private String hacUrl;
    private String hacUsername;
    private String hacPassword;
    private boolean dryRun = true;
    private boolean commit;
    private boolean forceEnableEmail = true;
    private boolean restoreNonProdAfterSend = true;
    private boolean headless;
    private int waitSeconds = 20;
    private String baseStoreUid = "cag";
    private List<String> emails = new ArrayList<>();
    private List<String> langs = new ArrayList<>(List.of("en", "zh"));
    private String orderCode = "";
    private String cartCode = "";
    private String shopTogetherId = "";
    private String productCode = "";
    private String consignmentCode = "";
    private String returnCode = "";
}
