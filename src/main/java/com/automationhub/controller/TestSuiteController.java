package com.automationhub.controller;

import com.automationhub.dto.TestSuiteRequest;
import com.automationhub.dto.TestSuiteResponse;
import com.automationhub.service.TestSuiteService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/test-suites")
@RequiredArgsConstructor
public class TestSuiteController {

    private final TestSuiteService service;

    /**
     * CREATE
     */
    @PostMapping
    public TestSuiteResponse create(
            @RequestBody TestSuiteRequest request) {

        return service.create(request);
    }

    /**
     * GET BY ID
     */
    @GetMapping("/{id}")
    public TestSuiteResponse getById(
            @PathVariable Long id) {

        return service.getById(id);
    }

    /**
     * GET ALL
     */
    @GetMapping
    public List<TestSuiteResponse> getAll() {

        return service.getAll();
    }

    @GetMapping("/code/{suiteCode}")
    public TestSuiteResponse getByCode(@PathVariable String suiteCode) {
        return service.getByCode(suiteCode);
    }

    /**
     * UPDATE
     */
    @PutMapping("/{id}")
    public TestSuiteResponse update(
            @PathVariable Long id,
            @RequestBody TestSuiteRequest request) {

        return service.update(id, request);
    }

    /**
     * DELETE
     */
    @DeleteMapping("/{id}")
    public void delete(
            @PathVariable Long id) {

        service.delete(id);
    }
}