package com.automationhub.controller;

import com.automationhub.dto.HacFileRequest;
import com.automationhub.dto.HacInspectorResponse;
import com.automationhub.dto.HacRewardsInspectorRequest;
import com.automationhub.service.HacOrderInspectorService;
import com.automationhub.service.HacRewardsInspectorService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/hac/inspector")
@RequiredArgsConstructor
public class HacInspectorController {

    private final HacOrderInspectorService hacOrderInspectorService;
    private final HacRewardsInspectorService hacRewardsInspectorService;

    @PostMapping("/run")
    public HacInspectorResponse run(@RequestBody(required = false) HacFileRequest request) {
        return hacOrderInspectorService.run(request == null ? new HacFileRequest() : request);
    }

    @PostMapping("/rewards")
    public HacInspectorResponse rewards(@RequestBody(required = false) HacRewardsInspectorRequest request) {
        return hacRewardsInspectorService.run(request == null ? new HacRewardsInspectorRequest() : request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", String.valueOf(exception.getMessage())));
    }
}
