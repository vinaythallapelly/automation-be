package com.automationhub.dto;

import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
public class DeleteArtifactsRequest {
    private List<String> ids;
}
