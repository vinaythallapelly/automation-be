package com.automationhub.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "uat")
public class UatProperties {

    private String baseStoreUid = "cag";

    private boolean playwrightHeadless = false;

    private int playwrightSlowMo = 500;

    private int playwrightEvidencePauseMs = 2000;

    private Storefront storefront = new Storefront();

    private Commerce commerce = new Commerce();

    private Hac hac = new Hac();

    private Backoffice backoffice = new Backoffice();

    private Occ occ = new Occ();

    @Getter
    @Setter
    public static class Storefront {
        private String baseUrl = "https://uat2.ishopchangi.com";
        private String homePath = "/en/home";
        private String productPath = "/en/product/{sku}";
        private String searchPath = "/en/search?query={sku}";
        private String cartPath = "/en/checkout/cart";
        private String checkoutPath = "/en/checkout";
        private String loginPath = "/en/login";
        private String orderDetailsPath = "/en/account/orders/{orderCode}";
        private String faqPath = "/en/support/faq";
        private String collectionMode = "tr";
        private String httpBasicUser = "isc";
        private String httpBasicPassword = "qD3Ftc";
        private String username = "isc";
        private String password = "qD3Ftc";
    }

    @Getter
    @Setter
    public static class Commerce {
        private String baseUrl = "https://sb-commerce-uat.ishopchangi.com";
    }

    @Getter
    @Setter
    public static class Hac {
        private String url = "https://sb-commerce-uat.ishopchangi.com/hac";
        private String username = "thallapelly.vinay";
        private String password = "thallapelly.vinay";
    }

    @Getter
    @Setter
    public static class Backoffice {
        private String url = "https://sb-commerce-uat.ishopchangi.com/backoffice";
        private String username = "thallapelly.vinay";
        private String password = "thallapelly.vinay";
        /** ImpEx Maker uid. Password from env, or uid when uid starts with emp.promo. */
        private String makerUsername = "emp.promomaker";
        private String makerPassword = "";
        /** ImpEx Control Owner uid. Password from env, or uid when uid starts with emp.promo. */
        private String ownerUsername = "emp.promoowner";
        private String ownerPassword = "";
    }

    @Getter
    @Setter
    public static class Occ {
        private String baseUrl = "https://sb-commerce-uat.ishopchangi.com/rest/v2";
        private String site = "cag";
        private String tokenUrl = "https://sb-commerce-uat.ishopchangi.com/authorizationserver/oauth/token";
        private String clientId = "cag_trusted_client";
        private String clientSecret = "Ch@ng1@2019";
        private String fields = "FULL";
        private String applyCrPath = "/users/{userId}/carts/{cartId}/changirewards";
        private String applyEvsPath = "/users/{userId}/carts/{cartId}/vouchers";
        private String cancelOrderPath = "/users/{userId}/orders/{orderCode}/cancellation";
    }
}
