package com.automationhub.controller;

import com.automationhub.dto.HacEmailTypeResponse;
import com.automationhub.dto.HacPromoNotifyRequest;
import com.automationhub.dto.HacPromoNotifyResponse;
import com.automationhub.service.HacPromoNotifyService;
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
@RequestMapping("/api/hac/promo-notify")
@RequiredArgsConstructor
public class HacPromoNotifyController {

    private final HacPromoNotifyService hacPromoNotifyService;

    @GetMapping("/emails")
    public List<HacEmailTypeResponse> emails() {
        return hacPromoNotifyService.emailTypes();
    }

    @GetMapping("/documents")
    public List<HacEmailTypeResponse> documents() {
        return hacPromoNotifyService.documentTypes();
    }

    @PostMapping("/preview")
    public HacPromoNotifyResponse preview(@RequestBody(required = false) HacPromoNotifyRequest request) {
        return hacPromoNotifyService.preview(request == null ? new HacPromoNotifyRequest() : request);
    }

    @PostMapping("/run")
    public HacPromoNotifyResponse run(@RequestBody(required = false) HacPromoNotifyRequest request) {
        return hacPromoNotifyService.run(request == null ? new HacPromoNotifyRequest() : request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", String.valueOf(exception.getMessage())));
    }
}
