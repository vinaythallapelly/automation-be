package com.automationhub.controller;

import com.automationhub.dto.EnvironmentResponse;
import com.automationhub.dto.SystemSettingsResponse;
import com.automationhub.service.HubSystemService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/system")
@RequiredArgsConstructor
public class SystemController {

    private final HubSystemService hubSystemService;

    @GetMapping("/environments")
    public List<EnvironmentResponse> environments() {
        return hubSystemService.environments();
    }

    @GetMapping("/settings")
    public SystemSettingsResponse settings() {
        return hubSystemService.settings();
    }
}
