package com.automationhub.controller;

import com.automationhub.dto.trex.TrexApiOperation;
import com.automationhub.dto.trex.TrexGraphqlRequest;
import com.automationhub.dto.trex.TrexGraphqlResponse;
import com.automationhub.dto.trex.TrexKeyRequest;
import com.automationhub.dto.trex.TrexKeyResponse;
import com.automationhub.dto.trex.TrexTargetResponse;
import com.automationhub.service.TrexUtilitiesService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/trex")
@RequiredArgsConstructor
public class TrexUtilitiesController {

    private final TrexUtilitiesService trexUtilitiesService;

    @GetMapping("/targets")
    public Map<String, Object> targets(@RequestParam(value = "env", required = false) String env) {
        List<TrexTargetResponse> targets = trexUtilitiesService.targets(env);
        return Map.of(
                "defaultTarget", trexUtilitiesService.defaultTarget(env),
                "targets", targets
        );
    }

    @PostMapping("/key")
    public TrexKeyResponse key(@RequestBody(required = false) TrexKeyRequest request) {
        return trexUtilitiesService.loadApiKey(request == null ? new TrexKeyRequest() : request);
    }

    @PostMapping("/graphql")
    public TrexGraphqlResponse graphql(@RequestBody TrexGraphqlRequest request) {
        return trexUtilitiesService.execute(request == null ? new TrexGraphqlRequest() : request);
    }

    @GetMapping("/apis")
    public List<TrexApiOperation> list() {
        return trexUtilitiesService.listApis();
    }

    @PostMapping("/apis")
    public TrexApiOperation create(@RequestBody TrexApiOperation operation) {
        return trexUtilitiesService.upsertApi(operation);
    }

    @PostMapping("/apis/upload")
    public List<TrexApiOperation> upload(@RequestBody List<TrexApiOperation> operations) {
        return trexUtilitiesService.uploadApis(operations);
    }

    @PutMapping("/apis/{id}")
    public TrexApiOperation update(@PathVariable String id, @RequestBody TrexApiOperation operation) {
        if (operation == null) {
            operation = new TrexApiOperation();
        }
        operation.setId(id);
        return trexUtilitiesService.upsertApi(operation);
    }

    @DeleteMapping("/apis/{id}")
    public void delete(@PathVariable String id) {
        trexUtilitiesService.deleteApi(id);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", String.valueOf(exception.getMessage())));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> server(IllegalStateException exception) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("error", String.valueOf(exception.getMessage())));
    }
}
