package com.automationhub.commerce.rewards.atlas;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "atlas")
public class AtlasProperties {
    /** Same host for local / UAT / SIT. Prod is not used. */
    private String baseUrl = "https://atlasapi-dev.changirewards.com";
    private String path = "/api/rewardscatalogue/getmyavailablerewards";
    private String apiKey;
    private int minRedeemablePoints = 1000;
    private int pointsToOneDollar = 200;
    private int cardNoLength = 19;
}
