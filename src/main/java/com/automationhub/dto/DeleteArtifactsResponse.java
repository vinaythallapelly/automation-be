package com.automationhub.dto;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

@Getter
@Builder
public class DeleteArtifactsResponse {
    private List<String> deleted;
    private List<String> skipped;
}
