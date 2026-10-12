package com.automationhub.entity;

import com.automationhub.enums.ExecutionType;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "actions")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Action {

    /**
     * Internal DB primary key
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Business ID
     * ACTION-00001
     */
    @Column(nullable = false, unique = true)
    private String actionId;

    /**
     * OPEN_STOREFRONT
     */
    @Column(nullable = false, unique = true)
    private String actionCode;

    /**
     * Open Storefront
     */
    @Column(nullable = false)
    private String actionName;

    @Enumerated(EnumType.STRING)
    private ExecutionType executionType;

    @PrePersist
    public void prePersist() {

        /**
         * Temporary value before insert
         */
        if (actionId == null) {
            actionId = "TEMP";
        }
    }

    @PostPersist
    public void postPersist() {

        /**
         * Generate final business ID
         */
        this.actionId = String.format(
                "ACTION-%05d",
                this.id
        );
    }
}