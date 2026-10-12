package com.automationhub.controller;

import com.automationhub.dto.ScheduleRequest;
import com.automationhub.dto.ScheduleResponse;
import com.automationhub.service.ScheduleService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/schedules")
@RequiredArgsConstructor
public class ScheduleController {

    private final ScheduleService scheduleService;

    @GetMapping
    public List<ScheduleResponse> list() {
        return scheduleService.list();
    }

    @PostMapping
    public ScheduleResponse create(@RequestBody ScheduleRequest request) {
        return scheduleService.create(request);
    }

    @PutMapping("/{jobId}")
    public ScheduleResponse update(@PathVariable String jobId, @RequestBody ScheduleRequest request) {
        return scheduleService.update(jobId, request);
    }

    @DeleteMapping("/{jobId}")
    public void delete(@PathVariable String jobId) {
        scheduleService.delete(jobId);
    }

    @PostMapping("/{jobId}/run")
    public ScheduleResponse runNow(@PathVariable String jobId) {
        return scheduleService.runNow(jobId);
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<Map<String, String>> failed(RuntimeException exception) {
        return ResponseEntity.badRequest().body(Map.of("error", String.valueOf(exception.getMessage())));
    }
}
