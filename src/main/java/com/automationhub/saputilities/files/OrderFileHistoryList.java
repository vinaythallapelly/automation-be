package com.automationhub.saputilities.files;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Getter
@Setter
@Builder
public class OrderFileHistoryList {
    @Builder.Default
    private int cap = 100;
    @Builder.Default
    private Map<String, Integer> counts = new LinkedHashMap<>();
    @Builder.Default
    private List<OrderFileHistoryEntry> files = new ArrayList<>();
}
