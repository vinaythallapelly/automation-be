package com.automationhub.controller;

import com.automationhub.dto.CreatePromotionRequest;
import com.automationhub.dto.CreatePromotionResponse;
import com.automationhub.service.CreatePromotionService;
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
@RequestMapping("/api/hac/create-promotion")
@RequiredArgsConstructor
public class CreatePromotionController {

    private final CreatePromotionService createPromotionService;

    @PostMapping("/run")
    public CreatePromotionResponse run(@RequestBody(required = false) CreatePromotionRequest request) {
        return createPromotionService.run(request == null ? new CreatePromotionRequest() : request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", String.valueOf(exception.getMessage())));
    }
}
