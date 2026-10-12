package com.automationhub.entity;

import com.automationhub.enums.RunStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "run_steps")
@Getter
@Setter
public class RunStep {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * RUN_STEP-00001
     */
    @Column(nullable = false, unique = true)
    private String runStepId;

    /**
     * RUN-00001
     */
    @Column(nullable = false)
    private String runId;

    /**
     * ACTION-00001
     */
    @Column(nullable = false)
    private String actionId;

    /**
     * OPEN_STOREFRONT
     */
    private String actionCode;

    @Column(nullable = false)
    private String actionName;

    /**
     * JSON map of step parameters
     */
    @Column(columnDefinition = "TEXT")
    private String parameters;

    /**
     * UI selected order
     */
    private Integer executionOrder;

    @Enumerated(EnumType.STRING)
    private RunStatus status;

    /**
     * Actual generated artifacts
     */
    private String screenshotPath;

    private String videoPath;

    @Column(columnDefinition = "TEXT")
    private String logs;

    private Long durationMs;

    private LocalDateTime startedAt;

    private LocalDateTime finishedAt;

    @PrePersist
    public void prePersist() {

        if (runStepId == null) {
            runStepId = "RUN_STEP-" + UUID.randomUUID();
        }

        if (status == null) {
            status = RunStatus.QUEUED;
        }
    }

    @PostPersist
    public void postPersist() {
        this.runStepId = String.format(
                "RUN_STEP-%05d",
                this.id
        );
    }
}