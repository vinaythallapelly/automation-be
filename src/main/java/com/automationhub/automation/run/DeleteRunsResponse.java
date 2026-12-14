package com.automationhub.automation.run;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

@Getter
@Builder
public class DeleteRunsResponse {

    private List<String> deleted;
    private List<String> skipped;
}
