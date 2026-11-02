package com.automationhub.dto.trex;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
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
@JsonIgnoreProperties(ignoreUnknown = true)
public class TrexApiOperation {
    private String id;
    private String name;
    private String query;
    private String body;
    private String description;
    private boolean builtIn;
    @Builder.Default
    private List<TrexParameter> parameters = new ArrayList<>();
}
