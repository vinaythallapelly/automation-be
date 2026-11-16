package com.automationhub.config;

import com.automationhub.commerce.OccHost;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashMap;
import java.util.Map;

@Getter
@Setter
@ConfigurationProperties(prefix = "commerce")
public class CommerceProperties {

    /**
     * Named OCC targets used by cagdevsf (local / uat / sit) plus optional localhost Hybris.
     */
    private Map<String, Target> targets = new LinkedHashMap<>();

    /**
     * Direct CIAM OIDC (same client as Hybris CIAMToken integration.impex).
     * Used when UAT {@code /ciam/token} cannot resolve preferRedirect host {@code dev}.
     */
    private String ciamTokenUrl = "https://uat-auth1.changiairport.com/oidc/op/v1.0/4_083EHoJrHrapb5XyILE8Gg/token";
    private String ciamUserinfoUrl = "https://uat-auth1.changiairport.com/oidc/op/v1.0/4_083EHoJrHrapb5XyILE8Gg/userinfo";
    private String ciamClientId = "5htA9RTVBsrbztpGKjtDrA8R";
    private String ciamClientSecret;
    private Ssl ssl = new Ssl();
    private String messageRelayUrl = "https://wz0bpn8bwa.execute-api.us-east-1.amazonaws.com/messageRelay";

    @Getter
    @Setter
    public static class Target {
        private String name;
        private String hostBase;
        private String tokenUrl;
        private String clientId = "cag_trusted_client";
        private String clientSecret = "Ch@ng1@2019";
        private boolean wechatEnabled = false;
        private String wechatClientId;
        private String wechatClientSecret;
        /**
         * WeChat / WCMP oauth token URL. UAT uses {@code /authorizationserver} query-string
         * client_credentials (not {@code /defaultauthorizationserver}).
         */
        private String wechatTokenUrl;
        private String defaultFields = "FULL";
        private String lang = "en";
        private String ciamLoginUrl;
        private String preferRedirect = "https://dev.ishopchangi.com/login";
        private String site = "cag";
        private String wsPath = "cagcommercewebservices/v2/cag";
        private String hacUrl;
        private String storefrontUrl;
        private String backofficeUrl;
    }

    public Target require(String env) {
        if (env == null || env.isBlank()) {
            throw new RuntimeException("Commerce env is required (local, uat, sit, localhost)");
        }
        String key = env.trim().toLowerCase();
        Target target = targets.get(key);
        if (target == null) {
            throw new RuntimeException("Unknown commerce env: " + env + ". Known: " + targets.keySet());
        }
        OccHost.apply(key, target);
        return target;
    }

    @Getter
    @Setter
    public static class Ssl {
        /**
         * UAT/DEV SAP certs are trusted by macOS/Postman but not by the JVM cacerts.
         */
        private boolean skipVerify = true;
    }
}
