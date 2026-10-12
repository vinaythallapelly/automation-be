package com.automationhub.repository;

import com.automationhub.entity.ScheduledJob;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ScheduledJobRepository extends JpaRepository<ScheduledJob, Long> {

    Optional<ScheduledJob> findByJobId(String jobId);

    List<ScheduledJob> findAllByOrderByCreatedAtDesc();

    List<ScheduledJob> findByActiveTrueAndNextRunAtLessThanEqual(LocalDateTime now);
}
