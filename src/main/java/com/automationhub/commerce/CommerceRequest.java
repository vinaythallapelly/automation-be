package com.automationhub.commerce;

import lombok.Getter;
import lombok.Setter;

import java.util.List;
import java.util.Map;

@Getter
@Setter
public class CommerceRequest {
    private String env;
    private String token;
    private String userId;
    private String cartId;
    private String query;
    /** OCC {@code GET /deals?tabs=} filter: platform, seller, brands, partners, foryou. Blank = all. */
    private String tabs;
    /** OCC {@code GET /deals?deliveryType=} e.g. HOMETRAVELLER. */
    private String deliveryType;
    private Integer currentPage;
    private Integer pageSize;
    private String productCode;
    private Long quantity;
    private Integer entryNumber;
    private String voucherId;
    /** True when the code comes from the voucher wallet. Typed codes leave this unset. */
    private Boolean voucherWallet;
    private Double redemptionValue;
    private String redemptionCycle;
    private String code;
    private String orderCode;
    private String clientId;
    private String clientSecret;
    private String reason;
    private String flightNumber;
    private String formattedDate;
    private String flightType;
    private String scheduledTime;
    private String encryptedValue;
    private String maskedCardNumber;
    private String expMonthCardInfo;
    private String expYearCardInfo;
    private String paymentType;
    private String storeCard;
    /** 2C2P token of a card already saved on the customer. Sent on the next credit-card payment. */
    private String storeCardUniqueID;
    /** OCC paymentdetails id used to remove a saved card. */
    private String paymentDetailsId;
    private String isIPP;
    private String cardHolderName;
    private String v3n6h1l5;
    private String lang;
    private String paymentResponse;
    private Map<String, Object> payload;
    private Map<String, Object> delivery;
    private Map<String, Object> collection;
    private String checkoutType;
    private String pwpCode;
    private Boolean oddEntry;
    private List<Map<String, Object>> selectedEntries;
    private String invoiceId;
    private String firstName;
    private String lastName;
    private String phone;
    private String line1;
    private String line2;
    private String town;
    private String postalCode;
    private String titleCode;
    private String fields;
    private String channel;
    private String referenceGuid;
    /** ShopTogether list id (ST… / WSO…), not the CIAM auth code. */
    private String listCode;
    private String weShopCartCode;
    private String offerCode;
    private String buyers;
    /** {@code shopper} (staff host) or {@code buyer} (friends & family). */
    private String shopTogetherRole;
    private Boolean campaign;
}
