package com.automationhub.saputilities.simulator;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class SimulatorRequest {
    private String env;
    private String hacUrl;
    private String hacUsername;
    private String hacPassword;
    private boolean headless;
    private String userUid = "";
    private String orderCode = "";
    private String paymentType = "creditcard";
    private String currency = "SGD";
    private List<SimulatorConsignmentInput> consignments = new ArrayList<>();
    private List<SimulatorCancellationInput> cancellations = new ArrayList<>();
    private List<String> outputs = new ArrayList<>();
}
