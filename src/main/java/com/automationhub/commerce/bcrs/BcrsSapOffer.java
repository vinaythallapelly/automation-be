package com.automationhub.commerce.bcrs;

public final class BcrsSapOffer {

    private final String productCode;
    private final boolean eligibleForBcrs;
    private final Double bcrsDepositAmount;
    private final Integer totalBcrsContainers;
    private final String offerId;

    public BcrsSapOffer(String productCode, boolean eligibleForBcrs, Double bcrsDepositAmount,
                        Integer totalBcrsContainers, String offerId) {
        this.productCode = productCode;
        this.eligibleForBcrs = eligibleForBcrs;
        this.bcrsDepositAmount = bcrsDepositAmount;
        this.totalBcrsContainers = totalBcrsContainers;
        this.offerId = offerId;
    }

    public String getProductCode() {
        return productCode;
    }

    public boolean isEligibleForBcrs() {
        return eligibleForBcrs;
    }

    public Double getBcrsDepositAmount() {
        return bcrsDepositAmount;
    }

    public Integer getTotalBcrsContainers() {
        return totalBcrsContainers;
    }

    public String getOfferId() {
        return offerId;
    }
}
