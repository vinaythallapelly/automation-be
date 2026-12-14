package com.automationhub.saputilities.simulator;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SimulatorBreakdownRow {
    private String name;
    private String value;
    private String formula;
    private String source;
    private String hybris;
}
