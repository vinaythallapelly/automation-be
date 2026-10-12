package com.automationhub.controller;

import com.automationhub.dto.HacReturnProcessAction;
import com.automationhub.dto.HacReturnProcessRequest;
import com.automationhub.dto.HacReturnProcessResponse;
import com.automationhub.service.HacReturnProcessService;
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
@RequestMapping("/api/hac/return-process")
@RequiredArgsConstructor
public class HacReturnProcessController {

    private final HacReturnProcessService hacReturnProcessService;

    @GetMapping("/actions")
    public List<HacReturnProcessAction> actions() {
        return hacReturnProcessService.actions();
    }

    @PostMapping("/lookup")
    public HacReturnProcessResponse lookup(@RequestBody(required = false) HacReturnProcessRequest request) {
        return hacReturnProcessService.lookup(request == null ? new HacReturnProcessRequest() : request);
    }

    @PostMapping("/failed")
    public HacReturnProcessResponse failed(@RequestBody(required = false) HacReturnProcessRequest request) {
        return hacReturnProcessService.listFailed(request == null ? new HacReturnProcessRequest() : request);
    }

    @PostMapping("/restart")
    public HacReturnProcessResponse restart(@RequestBody(required = false) HacReturnProcessRequest request) {
        return hacReturnProcessService.restart(request == null ? new HacReturnProcessRequest() : request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", String.valueOf(exception.getMessage())));
    }
}
