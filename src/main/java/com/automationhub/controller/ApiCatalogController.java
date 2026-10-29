package com.automationhub.controller;

import com.automationhub.dto.catalog.ApiCatalogFile;
import com.automationhub.dto.catalog.CatalogCollection;
import com.automationhub.dto.catalog.CatalogEnvironment;
import com.automationhub.dto.catalog.CatalogRequest;
import com.automationhub.service.ApiCatalogService;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/catalog")
@RequiredArgsConstructor
public class ApiCatalogController {

    private final ApiCatalogService apiCatalogService;

    @GetMapping
    public ApiCatalogFile get() {
        return apiCatalogService.getCatalog();
    }

    @PutMapping
    public ApiCatalogFile replace(@RequestBody ApiCatalogFile catalog) {
        return apiCatalogService.replaceCatalog(catalog);
    }

    @PostMapping("/collections")
    public CatalogCollection createCollection(@RequestBody CatalogCollection collection) {
        return apiCatalogService.upsertCollection(collection);
    }

    @PutMapping("/collections/{collectionId}")
    public CatalogCollection updateCollection(
            @PathVariable String collectionId,
            @RequestBody CatalogCollection collection
    ) {
        collection.setId(collectionId);
        return apiCatalogService.upsertCollection(collection);
    }

    @DeleteMapping("/collections/{collectionId}")
    public void deleteCollection(@PathVariable String collectionId) {
        apiCatalogService.deleteCollection(collectionId);
    }

    @PostMapping("/collections/{collectionId}/requests")
    public CatalogRequest createRequest(
            @PathVariable String collectionId,
            @RequestBody CatalogRequest request
    ) {
        return apiCatalogService.upsertRequest(collectionId, request);
    }

    @PutMapping("/collections/{collectionId}/requests/{requestId}")
    public CatalogRequest updateRequest(
            @PathVariable String collectionId,
            @PathVariable String requestId,
            @RequestBody CatalogRequest request
    ) {
        request.setId(requestId);
        return apiCatalogService.upsertRequest(collectionId, request);
    }

    @DeleteMapping("/collections/{collectionId}/requests/{requestId}")
    public void deleteRequest(@PathVariable String collectionId, @PathVariable String requestId) {
        apiCatalogService.deleteRequest(collectionId, requestId);
    }

    @PostMapping("/import")
    public ApiCatalogFile importCatalog(@RequestBody ApiCatalogFile incoming) {
        return apiCatalogService.importCatalog(incoming);
    }

    @PostMapping("/environments")
    public CatalogEnvironment createEnvironment(@RequestBody CatalogEnvironment environment) {
        return apiCatalogService.upsertEnvironment(environment);
    }

    @PutMapping("/environments/{environmentId}")
    public CatalogEnvironment updateEnvironment(
            @PathVariable String environmentId,
            @RequestBody CatalogEnvironment environment
    ) {
        environment.setId(environmentId);
        return apiCatalogService.upsertEnvironment(environment);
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
