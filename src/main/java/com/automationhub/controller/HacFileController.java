package com.automationhub.controller;

import com.automationhub.dto.HacFileRequest;
import com.automationhub.dto.HacFileResponse;
import com.automationhub.service.HacFileService;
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
@RequestMapping("/api/hac/files")
@RequiredArgsConstructor
public class HacFileController {

    private final HacFileService hacFileService;

    @PostMapping("/preview")
    public HacFileResponse preview(@RequestBody(required = false) HacFileRequest request) {
        return hacFileService.preview(request == null ? new HacFileRequest() : request);
    }

    @PostMapping("/run")
    public HacFileResponse run(@RequestBody(required = false) HacFileRequest request) {
        return hacFileService.run(request == null ? new HacFileRequest() : request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", String.valueOf(exception.getMessage())));
    }
}
