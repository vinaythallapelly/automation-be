package com.automationhub.orderoperations.process;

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
public class HacReturnProcessAction {
    private String id;
    private String type;
    private String label;
    private String nextId;
    private String eventSuffix;
}
