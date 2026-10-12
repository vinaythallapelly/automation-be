package com.automationhub.controller;

import com.automationhub.dto.HacProcessCatalog;
import com.automationhub.dto.HacReturnProcessRequest;
import com.automationhub.dto.HacReturnProcessResponse;
import com.automationhub.service.HacConsignmentProcessService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/hac/consignment-process")
@RequiredArgsConstructor
public class HacConsignmentProcessController {

    private final HacConsignmentProcessService hacConsignmentProcessService;

    @GetMapping("/catalogs")
    public List<HacProcessCatalog> catalogs() {
        return hacConsignmentProcessService.catalogs();
    }

    @GetMapping("/actions")
    public Object actions(@RequestParam(value = "definition", required = false) String definition) {
        if (definition != null && !definition.isBlank()) {
            return hacConsignmentProcessService.actionsFor(definition);
        }
        return hacConsignmentProcessService.catalogs();
    }

    @PostMapping("/lookup")
    public HacReturnProcessResponse lookup(@RequestBody(required = false) HacReturnProcessRequest request) {
        return hacConsignmentProcessService.lookup(request == null ? new HacReturnProcessRequest() : request);
    }

    @PostMapping("/restart")
    public HacReturnProcessResponse restart(@RequestBody(required = false) HacReturnProcessRequest request) {
        return hacConsignmentProcessService.restart(request == null ? new HacReturnProcessRequest() : request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", String.valueOf(exception.getMessage())));
    }
}
