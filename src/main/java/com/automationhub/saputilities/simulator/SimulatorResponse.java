package com.automationhub.saputilities.simulator;

import com.automationhub.saputilities.files.HacFilePayload;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SimulatorResponse {
    private boolean ok;
    private String env;
    private String hacUrl;
    private String orderCode;
    private boolean dummy;
    private String mode;
    private List<String> outputs;
    private List<HacFilePayload> files;
    private List<SimulatorBreakdownRow> breakdown;
    private String reconciliation;
    private String script;
    private String output;
    private String error;

    public static SimulatorResponse empty() {
        return SimulatorResponse.builder()
                .files(new ArrayList<>())
                .breakdown(new ArrayList<>())
                .outputs(new ArrayList<>())
                .build();
    }
}
