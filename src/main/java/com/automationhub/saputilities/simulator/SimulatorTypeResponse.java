package com.automationhub.saputilities.simulator;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class SimulatorTypeResponse {
    private String id;
    private String label;
    private String format;
    private String needs;
    private boolean refund;
}
