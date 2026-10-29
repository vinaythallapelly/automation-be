package com.automationhub.controller;

import com.automationhub.dto.HacDocumentRequest;
import com.automationhub.dto.HacEmailTypeResponse;
import com.automationhub.dto.HacFileResponse;
import com.automationhub.service.HacDocumentService;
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
@RequestMapping("/api/hac/documents")
@RequiredArgsConstructor
public class HacDocumentController {

    private final HacDocumentService hacDocumentService;

    @GetMapping("/types")
    public List<HacEmailTypeResponse> types() {
        return hacDocumentService.types();
    }

    @PostMapping("/preview")
    public HacFileResponse preview(@RequestBody(required = false) HacDocumentRequest request) {
        return hacDocumentService.preview(request == null ? new HacDocumentRequest() : request);
    }

    @PostMapping("/run")
    public HacFileResponse run(@RequestBody(required = false) HacDocumentRequest request) {
        return hacDocumentService.run(request == null ? new HacDocumentRequest() : request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", String.valueOf(exception.getMessage())));
    }
}
