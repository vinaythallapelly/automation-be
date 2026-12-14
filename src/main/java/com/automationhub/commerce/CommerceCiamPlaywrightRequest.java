package com.automationhub.commerce;

import lombok.Data;

@Data
public class CommerceCiamPlaywrightRequest {
    private String env;
    private String channel;
    private String email;
    /** Optional when password is already stored in place-users. */
    private String password;
    private boolean headless = true;
}
