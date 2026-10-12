package com.automationhub.controller;

import com.automationhub.dto.ArtifactResponse;
import com.automationhub.dto.DeleteArtifactsRequest;
import com.automationhub.dto.DeleteArtifactsResponse;
import com.automationhub.service.ArtifactService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/artifacts")
@RequiredArgsConstructor
public class ArtifactController {

    private final ArtifactService artifactService;

    @GetMapping
    public List<ArtifactResponse> list(@RequestParam(required = false) String type) {
        return artifactService.list(type);
    }

    @PostMapping("/delete")
    public DeleteArtifactsResponse delete(@RequestBody DeleteArtifactsRequest request) {
        return artifactService.delete(request == null ? null : request.getIds());
    }
}
