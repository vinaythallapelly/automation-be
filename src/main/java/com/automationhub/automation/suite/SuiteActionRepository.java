package com.automationhub.automation.suite;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SuiteActionRepository
        extends JpaRepository<SuiteAction, String> {

    java.util.List<SuiteAction> findBySuiteIdOrderByExecutionOrderAsc(String suiteId);

    void deleteBySuiteId(String suiteId);
}