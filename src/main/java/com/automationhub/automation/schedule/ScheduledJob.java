package com.automationhub.automation.schedule;

import com.automationhub.enums.Environment;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "scheduled_jobs")
@Getter
@Setter
public class ScheduledJob {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String jobId;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String suiteId;

    /** SUITE (Playwright) or RETURN_PROCESS_V4 (failed Hybris return processes). */
    private String jobKind;

    /** Commerce / HAC env key for RETURN_PROCESS_V4 jobs (local, uat, sit). */
    private String targetEnv;

    @Enumerated(EnumType.STRING)
    private Environment environment;

    @Column(nullable = false)
    private String cronExpression;

    private boolean active = true;

    private boolean builtIn;

    private Integer maxPerRun;

    @Column(length = 4000)
    private String lastResult;

    private LocalDateTime lastRunAt;

    private LocalDateTime nextRunAt;

    private LocalDateTime createdAt;

    @PrePersist
    public void prePersist() {
        if (jobId == null) {
            jobId = "TEMP";
        }
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
        if (environment == null) {
            environment = Environment.UAT;
        }
    }

    @PostPersist
    public void postPersist() {
        if (jobId == null || "TEMP".equals(jobId)) {
            this.jobId = String.format("JOB-%05d", this.id);
        }
    }
}
