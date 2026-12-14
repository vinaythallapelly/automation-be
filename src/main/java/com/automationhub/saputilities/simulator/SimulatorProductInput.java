package com.automationhub.saputilities.simulator;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class SimulatorProductInput {
    private String code = "";
    private String offerCode = "";
    private String name = "";
    private int qty = 1;
    private String price = "";
}
