package com.automationhub.artifacts;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Builder
public class ArtifactResponse {

    private String id;
    private String runId;
    private String type;
    private String name;
    private String path;
    private long sizeBytes;
    private String environmentName;
    private String suiteName;
    private String createdAt;
}
