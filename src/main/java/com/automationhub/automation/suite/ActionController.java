package com.automationhub.automation.suite;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/actions")
@RequiredArgsConstructor
public class ActionController {

    private final ActionService service;

    /**
     * CREATE
     */
    @PostMapping("/{create}")
    public ActionResponse create(
            @RequestBody ActionRequest request) {

        return service.create(request);
    }

    /**
     * GET BY ID
     */
    @GetMapping("/{id}")
    public ActionResponse getById(
            @PathVariable String id) {

        return service.getById(id);
    }

    /**
     * GET ALL
     */
    @GetMapping
    public List<ActionResponse> getAll() {

        return service.getAll();
    }

    /**
     * UPDATE
     */
    @PutMapping("/{id}")
    public ActionResponse update(
            @PathVariable String id,
            @RequestBody ActionRequest request) {

        return service.update(id, request);
    }

    /**
     * DELETE
     */
    @DeleteMapping("/{id}")
    public void delete(
            @PathVariable String id) {

        service.delete(id);
    }
}