package com.automationhub.controller;

import com.automationhub.dto.EnvironmentResponse;
import com.automationhub.dto.EnvironmentUpdateRequest;
import com.automationhub.dto.SystemSettingsResponse;
import com.automationhub.service.HubSystemService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/system")
@RequiredArgsConstructor
public class SystemController {

    private final HubSystemService hubSystemService;

    @GetMapping("/environments")
    public List<EnvironmentResponse> environments() {
        return hubSystemService.environments();
    }

    @PostMapping("/environments")
    public EnvironmentResponse createEnvironment(@RequestBody(required = false) EnvironmentUpdateRequest request) {
        return hubSystemService.create(request == null ? new EnvironmentUpdateRequest() : request);
    }

    @PutMapping("/environments/{id}")
    public EnvironmentResponse updateEnvironment(
            @PathVariable String id,
            @RequestBody(required = false) EnvironmentUpdateRequest request) {
        return hubSystemService.update(id, request == null ? new EnvironmentUpdateRequest() : request);
    }

    @GetMapping("/settings")
    public SystemSettingsResponse settings() {
        return hubSystemService.settings();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", String.valueOf(exception.getMessage())));
    }
}
