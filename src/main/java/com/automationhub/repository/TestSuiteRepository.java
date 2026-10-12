package com.automationhub.repository;

import com.automationhub.entity.TestSuite;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TestSuiteRepository
        extends JpaRepository<TestSuite, Long> {

    boolean existsBySuiteCode(String suiteCode);

    java.util.Optional<TestSuite> findBySuiteCode(String suiteCode);

    java.util.Optional<TestSuite> findBySuiteId(String suiteId);

    java.util.List<TestSuite> findAllByOrderBySortOrderAscIdAsc();
}