package com.automationhub.repository;

import com.automationhub.entity.SuiteAction;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SuiteActionRepository
        extends JpaRepository<SuiteAction, String> {

    java.util.List<SuiteAction> findBySuiteIdOrderByExecutionOrderAsc(String suiteId);

    void deleteBySuiteId(String suiteId);
}