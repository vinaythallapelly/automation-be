package com.automationhub.service;

import com.automationhub.dto.SuiteActionRequest;
import com.automationhub.dto.TestSuiteRequest;
import com.automationhub.dto.TestSuiteResponse;
import com.automationhub.entity.SuiteAction;
import com.automationhub.entity.TestSuite;
import com.automationhub.execution.JsonParams;
import com.automationhub.repository.SuiteActionRepository;
import com.automationhub.repository.TestSuiteRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
public class TestSuiteService {

    private final TestSuiteRepository repository;
    private final SuiteActionRepository suiteActionRepository;
    private final JsonParams jsonParams;

    /**
     * CREATE
     */
    public TestSuiteResponse create(
            TestSuiteRequest request) {

        if (repository.existsBySuiteCode(
                request.getSuiteCode())) {

            throw new RuntimeException(
                    "Suite code already exists"
            );
        }

        TestSuite suite = TestSuite.builder()
                .suiteId("TEMP")
                .suiteCode(request.getSuiteCode())
                .suiteName(request.getSuiteName())
                .active(request.getActive())
                .sortOrder(Integer.MAX_VALUE)
                .build();

        TestSuite savedSuite = repository.save(suite);

        if (request.getActions() != null) {
            for (SuiteActionRequest action :
                    request.getActions()) {

                SuiteAction suiteAction =
                        SuiteAction.builder()
                                .suiteId(savedSuite.getSuiteId())
                                .actionId(action.getActionId())
                                .executionOrder(
                                        action.getExecutionOrder()
                                )
                                .parameters(jsonParams.stringify(action.getParameters()))
                                .build();

                suiteActionRepository.save(suiteAction);
            }
        }

        return mapToResponse(savedSuite);
    }

    /**
     * GET BY ID
     */
    public TestSuiteResponse getById(Long id) {

        TestSuite suite = repository.findById(id)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Test suite not found"
                        ));

        return mapToResponse(suite);
    }

    /**
     * GET ALL
     */
    public List<TestSuiteResponse> getAll() {

        return repository.findAllByOrderBySortOrderAscIdAsc()
                .stream()
                .sorted(Comparator
                        .comparingInt((TestSuite suite) -> suite.getSortOrder() == null ? Integer.MAX_VALUE : suite.getSortOrder())
                        .thenComparing(TestSuite::getId, Comparator.nullsLast(Long::compareTo)))
                .map(this::mapToResponse)
                .toList();
    }

    public TestSuiteResponse getByCode(String suiteCode) {
        TestSuite suite = repository.findBySuiteCode(suiteCode)
                .orElseThrow(() -> new RuntimeException("Test suite not found"));
        return mapToResponse(suite);
    }

    /**
     * UPDATE
     */
    public TestSuiteResponse update(
            Long id,
            TestSuiteRequest request) {

        TestSuite suite = repository.findById(id)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Test suite not found"
                        ));

        suite.setSuiteCode(request.getSuiteCode());
        suite.setSuiteName(request.getSuiteName());
        suite.setActive(request.getActive());

        TestSuite updatedSuite =
                repository.save(suite);

        return mapToResponse(updatedSuite);
    }

    /**
     * DELETE
     */
    public void delete(Long id) {

        TestSuite suite = repository.findById(id)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Test suite not found"
                        ));

        repository.delete(suite);
    }

    /**
     * ENTITY -> RESPONSE
     */
    private TestSuiteResponse mapToResponse(
            TestSuite suite) {

        return TestSuiteResponse.builder()
                .suiteId(suite.getSuiteId())
                .suiteCode(suite.getSuiteCode())
                .suiteName(suite.getSuiteName())
                .active(suite.getActive())
                .sortOrder(suite.getSortOrder())
                .build();
    }
}