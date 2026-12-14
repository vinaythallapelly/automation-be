package com.automationhub.saputilities.files;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class HacFileRequest {
    private String env;
    private String hacUrl;
    private String hacUsername;
    private String hacPassword;
    private String orderCode;
    private boolean includeXml = true;
    private boolean includeTxt = true;
    private boolean includeCdi = true;
    private boolean includeMasterSales = true;
    private boolean includeMerchantSales = true;
    private boolean includeReturnXml = true;
    private boolean includeReturnTxt = true;
    private boolean includeReturnCdi = true;
    private boolean includeShopTogether = true;
    private boolean includeShopTogetherRefund = true;
    private boolean includeCustomerFile;
    private String txtFromDate;
    private String txtToDate;
    private String cdiFromDate;
    private String cdiToDate;
    private String masterFromDate;
    private String masterToDate;
    private boolean generateIfMissing;
    private boolean forceGenerate;
    private boolean printContent = true;
    private boolean commit;
    private boolean headless;
    private int generateWaitSeconds = 300;
    private int txtSearchDays = 30;
    private int searchDaysAfter = 7;
    private int maxPrintChars = 150000;
}
