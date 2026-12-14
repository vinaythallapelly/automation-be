package com.automationhub.orderoperations.batch;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

public final class PlaceOrderModels {

    private PlaceOrderModels() {
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class BatchRequest {
        private String env;
        private String token;
        private String userId;
        private String email;
        private String channel;
        private String hubOrigin;
        private boolean headless = false;
        private boolean validateCart;
        private String paymentType = "ATOME";
        private String fallbackPaymentType = "creditcard";
        private String testCard = "4111111111111111";
        private List<OrderSpec> orders = new ArrayList<>();
        private List<CustomerSpec> customers = new ArrayList<>();
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CustomerSpec {
        private String email;
        private String password;
        private String accessToken;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class OrderSpec {
        private String id;
        private String userSource = "current";
        private String email;
        private String password;
        private String accessToken;
        private int copies = 1;
        private String paymentType;
        private String fallbackPaymentType;
        private String voucherCodes;
        private String crMode = "off";
        private Double crAmount;
        private String evsMode = "off";
        private Double evsAmount;
        private List<ConsignmentSpec> consignments = new ArrayList<>();
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ConsignmentSpec {
        private String id;
        private String checkoutType;
        private String flightNumber;
        private String flightDate;
        private String collectionDate;
        private String collectionSlot;
        private String collectionCode;
        private String contactNumber;
        private String firstName;
        private String lastName;
        private String line1;
        private String postalCode;
        private String phone;
        private List<ProductSpec> products = new ArrayList<>();
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ProductSpec {
        private String code;
        private String offerCode;
        private String name;
        private Integer qty = 1;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class JobSummary {
        private String jobId;
        private String status;
        private String env;
        private int orderCount;
        private int workerCount;
        private int completed;
        private int failed;
        private String startedAt;
        private String finishedAt;
        private String message;
        private List<String> emails = new ArrayList<>();
        private List<String> orderCodes = new ArrayList<>();
        private boolean canRerun;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class BatchStatus {
        private String jobId;
        private String status = "queued";
        private String env;
        private boolean headless;
        private int orderCount;
        private int consignmentCount;
        private int productCount;
        private int workerCount;
        private int maxWorkers;
        private int completed;
        private int failed;
        private String startedAt;
        private String finishedAt;
        private String evidencePath;
        private String message;
        private BatchRequest recipe;
        private final List<SessionStatus> sessions = new CopyOnWriteArrayList<>();
        private final List<Map<String, Object>> evidence = new CopyOnWriteArrayList<>();
        private final List<String> screenshots = new CopyOnWriteArrayList<>();
        @JsonIgnore
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SessionStatus {
        private int index;
        private String orderId;
        private String userKey;
        private String email;
        private String status = "queued";
        private String phase = "queued";
        private String detail;
        private String cartId;
        private String orderCode;
        private String paymentType;
        private String workerId;
        private final List<String> steps = new CopyOnWriteArrayList<>();
        private final List<String> screenshots = new CopyOnWriteArrayList<>();
        private final List<Map<String, Object>> calls = new CopyOnWriteArrayList<>();
    }
}
