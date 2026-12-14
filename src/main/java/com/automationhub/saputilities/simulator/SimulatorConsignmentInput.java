package com.automationhub.saputilities.simulator;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class SimulatorConsignmentInput {
    private String checkoutType = "";
    private String flightNumber = "";
    private String flightDate = "";
    private List<SimulatorProductInput> products = new ArrayList<>();
}
