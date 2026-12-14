package com.automationhub.artifacts;

import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
public class DeleteArtifactsRequest {
    private List<String> ids;
}
