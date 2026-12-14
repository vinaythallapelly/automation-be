package com.automationhub.automation.run;

import com.automationhub.enums.Environment;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
public class RunRequest {

    private String suiteId;

    /**
     * FULL / CUSTOM
     */
    private String runMode;

    private Environment environment;

    private String storefrontUsername;

    private String storefrontPassword;

    /**
     * UAT2 HTTP basic (Playwright). Overrides env/config for this run.
     */
    private String httpBasicUser;

    private String httpBasicPassword;

    private String hacUsername;

    private String hacPassword;

    private String backofficeUsername;

    private String backofficePassword;

    private Boolean captureScreenshots;

    private Boolean captureVideo;

    private Boolean captureLogs;

    /**
     * How many BCRS Yes base products to verify on PLP. Default 1, max 25.
     */
    private Integer bcrsProductCount;

    /**
     * Optional MP codes from the run UI. If set, HAC groovy is skipped.
     */
    private String bcrsMpNumbers;

    /**
     * Storefront locale: en or zh.
     */
    private String locale;

    private String cartOperations;

    private Integer cartAddQty;

    private Integer cartIncreaseQty;

    private Integer cartDecreaseQty;

    private String cartCollection;

    private Boolean cartPlaceOrder;

    /**
     * Optional trigger source when auth is absent (scheduler).
     */
    private String triggeredBy;

    /**
     * User selected actions
     */
    private List<SelectedActionRequest> actions;
}