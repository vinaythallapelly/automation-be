package com.automationhub.controller;

import com.automationhub.dto.HttpProxyRequest;
import com.automationhub.dto.HttpProxyResponse;
import com.automationhub.service.HttpProxyService;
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
@RequestMapping("/api/http")
@RequiredArgsConstructor
public class HttpProxyController {

    private final HttpProxyService httpProxyService;

    @PostMapping("/proxy")
    public HttpProxyResponse proxy(@RequestBody HttpProxyRequest request) {
        return httpProxyService.execute(request == null ? new HttpProxyRequest() : request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", String.valueOf(exception.getMessage())));
    }
}
