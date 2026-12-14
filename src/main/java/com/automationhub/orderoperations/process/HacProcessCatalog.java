package com.automationhub.orderoperations.process;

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
public class HacProcessCatalog {
    private String id;
    private String kind;
    private String label;
    @Builder.Default
    private List<HacReturnProcessAction> actions = new ArrayList<>();
}
