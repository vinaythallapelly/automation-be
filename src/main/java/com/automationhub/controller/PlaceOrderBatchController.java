package com.automationhub.controller;

import com.automationhub.commerce.CommerceException;
import com.automationhub.placeorder.PlaceOrderBatchService;
import com.automationhub.placeorder.PlaceOrderModels;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientException;

import java.util.Map;

@RestController
@RequestMapping("/api/commerce/place-batch")
@RequiredArgsConstructor
public class PlaceOrderBatchController {

    private final PlaceOrderBatchService placeOrderBatchService;

    @PostMapping
    public PlaceOrderModels.BatchStatus start(@RequestBody PlaceOrderModels.BatchRequest request) {
        return placeOrderBatchService.start(request);
    }

    @GetMapping("/{jobId}")
    public PlaceOrderModels.BatchStatus get(@PathVariable String jobId) {
        return placeOrderBatchService.get(jobId);
    }

    @PutMapping("/{jobId}/cancel")
    public PlaceOrderModels.BatchStatus cancel(@PathVariable String jobId) {
        return placeOrderBatchService.cancel(jobId);
    }

    @ExceptionHandler({CommerceException.class, RestClientException.class, IllegalStateException.class})
    public ResponseEntity<Map<String, String>> onError(Exception exception) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("error", String.valueOf(exception.getMessage())));
    }
}
