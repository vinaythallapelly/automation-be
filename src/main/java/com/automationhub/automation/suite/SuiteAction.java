package com.automationhub.automation.suite;

import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

@Entity
@Table(name = "suite_actions")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SuiteAction {

    @Id
    private String id;

    private String suiteId;

    private String actionId;

    /**
     * Important
     * Execution sequence
     */
    private Integer executionOrder;

    /**
     * JSON map of step parameters (sku, qty, expectedDeposit, ...)
     */
    @Column(columnDefinition = "TEXT")
    private String parameters;

    @PrePersist
    public void prePersist() {

        if (id == null) {
            id = "SUITE_ACTION-" + UUID.randomUUID();
        }
    }
}