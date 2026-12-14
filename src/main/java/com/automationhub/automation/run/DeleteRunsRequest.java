package com.automationhub.automation.run;

import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
public class DeleteRunsRequest {

    private List<String> runIds;
}
