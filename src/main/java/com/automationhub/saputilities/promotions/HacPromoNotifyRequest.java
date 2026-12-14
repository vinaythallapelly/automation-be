package com.automationhub.saputilities.promotions;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class HacPromoNotifyRequest {
    private String env;
    private String hacUrl;
    private String hacUsername;
    private String hacPassword;
    private boolean dryRun = true;
    private boolean commit;
    private boolean forceEnableEmail = true;
    private boolean restoreNonProdAfterSend = true;
    private boolean generatePdfs = true;
    private boolean presign = true;
    private boolean headless;
    private int waitSeconds = 20;
    private int orderScan = 80;
    private String baseStoreUid = "cag";
    private String testerEmail = "";
    private String orderCode = "";
    private String envFolder = "";
    private List<String> emails = new ArrayList<>();
    private List<String> documents = new ArrayList<>();
    private List<String> langs = new ArrayList<>(List.of("en", "zh"));
}
