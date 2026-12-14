package com.automationhub.saputilities.email;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

@Getter
@Builder
public class HacEmailTypeResponse {
    private String id;
    private String label;
    private String needs;
    private String populate;
    private List<String> fields;
}
