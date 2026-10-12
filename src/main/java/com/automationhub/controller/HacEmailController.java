package com.automationhub.controller;

import com.automationhub.dto.HacEmailRequest;
import com.automationhub.dto.HacEmailResponse;
import com.automationhub.dto.HacEmailTypeResponse;
import com.automationhub.service.HacEmailService;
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
@RequestMapping("/api/hac/emails")
@RequiredArgsConstructor
public class HacEmailController {

    private final HacEmailService hacEmailService;

    @GetMapping("/types")
    public List<HacEmailTypeResponse> types() {
        return hacEmailService.types();
    }

    @PostMapping("/preview")
    public HacEmailResponse preview(@RequestBody HacEmailRequest request) {
        return hacEmailService.preview(request == null ? new HacEmailRequest() : request);
    }

    @PostMapping("/run")
    public HacEmailResponse run(@RequestBody HacEmailRequest request) {
        return hacEmailService.run(request == null ? new HacEmailRequest() : request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", String.valueOf(exception.getMessage())));
    }
}
