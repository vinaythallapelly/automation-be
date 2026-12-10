package com.automationhub.controller;

import com.automationhub.dto.HacSolrIndexRequest;
import com.automationhub.dto.HacSolrIndexResponse;
import com.automationhub.service.HacSolrIndexService;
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
@RequestMapping("/api/hac/solr-index")
@RequiredArgsConstructor
public class HacSolrIndexController {

    private final HacSolrIndexService hacSolrIndexService;

    @PostMapping("/run")
    public HacSolrIndexResponse run(@RequestBody(required = false) HacSolrIndexRequest request) {
        return hacSolrIndexService.run(request == null ? new HacSolrIndexRequest() : request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", String.valueOf(exception.getMessage())));
    }
}
