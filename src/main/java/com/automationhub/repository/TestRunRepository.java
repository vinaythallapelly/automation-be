package com.automationhub.repository;

import com.automationhub.enums.RunStatus;
import com.automationhub.entity.TestRun;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TestRunRepository
        extends JpaRepository<TestRun, Long> {

    Optional<TestRun> findByRunId(String runId);

    Optional<TestRun> findById(String id);

    List<TestRun> findByStatusOrderByStartedAtDesc(
            RunStatus status
    );

    List<TestRun> findAllByOrderByStartedAtDesc();
}