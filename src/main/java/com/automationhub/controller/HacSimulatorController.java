package com.automationhub.controller;

import com.automationhub.dto.simulator.SimulatorRequest;
import com.automationhub.dto.simulator.SimulatorResponse;
import com.automationhub.dto.simulator.SimulatorTypeResponse;
import com.automationhub.service.HacSimulatorService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/hac/simulator")
@RequiredArgsConstructor
public class HacSimulatorController {

    private final HacSimulatorService hacSimulatorService;

    @GetMapping("/types")
    public List<SimulatorTypeResponse> types() {
        return hacSimulatorService.types();
    }

    @PostMapping("/preview")
    public SimulatorResponse preview(@RequestBody(required = false) SimulatorRequest request) {
        return hacSimulatorService.preview(request == null ? new SimulatorRequest() : request);
    }

    @PostMapping("/run")
    public SimulatorResponse run(@RequestBody(required = false) SimulatorRequest request) {
        return hacSimulatorService.run(request == null ? new SimulatorRequest() : request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", String.valueOf(exception.getMessage())));
    }
}
