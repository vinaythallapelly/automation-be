package com.automationhub.service;

import com.automationhub.dto.ActionRequest;
import com.automationhub.dto.ActionResponse;
import com.automationhub.entity.Action;
import com.automationhub.repository.ActionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ActionService {

    private final ActionRepository repository;

    /**
     * CREATE
     */
    public ActionResponse create(ActionRequest request) {

        if (repository.existsByActionCode(request.getActionCode())) {
            throw new RuntimeException("Action code already exists");
        }

        Action action = Action.builder()
                .actionCode(request.getActionCode())
                .actionName(request.getActionName())
                .executionType(request.getExecutionType())
                .build();

        Action savedAction = repository.save(action);
        savedAction.setActionId(String.format("ACTION-%05d", savedAction.getId()));
        savedAction = repository.save(savedAction);

        return mapToResponse(savedAction);
    }

    /**
     * GET BY ID
     */
    public ActionResponse getById(String id) {

        Action action = repository.findByActionId(id)
                .orElseThrow(() ->
                        new RuntimeException("Action not found"));

        return mapToResponse(action);
    }

    /**
     * GET ALL
     */
    public List<ActionResponse> getAll() {

        return repository.findAll()
                .stream()
                .map(this::mapToResponse)
                .toList();
    }

    /**
     * UPDATE
     */
    public ActionResponse update(
            String id,
            ActionRequest request) {

        Action action = repository.findByActionId(id)
                .orElseThrow(() ->
                        new RuntimeException("Action not found"));

        action.setActionCode(request.getActionCode());
        action.setActionName(request.getActionName());
        action.setExecutionType(request.getExecutionType());

        Action updatedAction = repository.save(action);

        return mapToResponse(updatedAction);
    }

    /**
     * DELETE
     */
    public void delete(String id) {

        Action action = repository.findByActionId(id)
                .orElseThrow(() ->
                        new RuntimeException("Action not found"));

        repository.delete(action);
    }

    /**
     * ENTITY -> RESPONSE
     */
    private ActionResponse mapToResponse(Action action) {

        return ActionResponse.builder()
                .id(action.getActionId())
                .actionCode(action.getActionCode())
                .actionName(action.getActionName())
                .executionType(action.getExecutionType())
                .build();
    }
}