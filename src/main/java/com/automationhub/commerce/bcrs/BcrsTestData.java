package com.automationhub.commerce.bcrs;

import lombok.Getter;
import lombok.Setter;

import java.util.HashMap;
import java.util.Map;

@Getter
@Setter
public class BcrsTestData {

    private String baseStoreUid = "cag";
    private double depositPerContainer = 0.10;
    private double sixPackDeposit = 0.60;
    private double promoMinSpend = 50.00;
    private double freeShipMin = 50.00;
    private Map<String, Sku> skus = new HashMap<>();
    private Map<String, User> users = new HashMap<>();
    private Map<String, String> queries = new HashMap<>();
    private Checkout checkout = new Checkout();

    @Getter
    @Setter
    public static class Sku {
        private String code = "";
        private String productCode = "";
        private boolean eligibleForBcrs;
        private double bcrsDepositAmount;
        private int totalBcrsContainers;
        private double unitPrice;
    }

    @Getter
    @Setter
    public static class User {
        private String username = "";
        private String userId = "anonymous";
    }

    @Getter
    @Setter
    public static class Checkout {
        private String email = "thallapellyvinay2022@gmail.com";
        private String password = "05May1998";
        private String firstName = "Vinay";
        private String lastName = "Automation";
        private String postalCode = "500005";
        private String unit = "#12-45";
        private String phoneNumber = "87654321";
        private String block = "5";
        private String addressLine1 = "Changi Village Road";
        private String addressLine2 = "CAG";
        private String flightPrefix = "TR";
        private int daysFromToday = 5;
        private String cardName = "Vinay";
        private String cardNumber = "4111111111111111";
        private String cvc = "123";
        private String otp = "123456";
    }
}
