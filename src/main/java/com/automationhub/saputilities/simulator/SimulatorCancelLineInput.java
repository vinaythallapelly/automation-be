package com.automationhub.saputilities.simulator;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class SimulatorCancelLineInput {
    private String productCode = "";
    private int qty;
}
