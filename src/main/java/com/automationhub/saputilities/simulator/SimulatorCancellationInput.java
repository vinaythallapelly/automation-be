package com.automationhub.saputilities.simulator;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class SimulatorCancellationInput {
    private String source = "SAP";
    private String mode = "full";
    private int consignmentIndex;
    private List<SimulatorCancelLineInput> lines = new ArrayList<>();
}
