package com.automationhub.repository;

import com.automationhub.entity.RunStep;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface RunStepRepository
        extends JpaRepository<RunStep, Long> {

    List<RunStep> findByRunIdOrderByExecutionOrderAsc(
            String runId
    );

    List<RunStep> findByRunIdInOrderByExecutionOrderAsc(Collection<String> runIds);

    void deleteByRunId(String runId);
}