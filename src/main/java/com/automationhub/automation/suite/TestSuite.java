package com.automationhub.automation.suite;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "test_suites")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TestSuite {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * TEST_SUITE-00001
     */
    @Column(nullable = false, unique = true)
    private String suiteId;

    /**
     * CART_FLOW
     */
    @Column(nullable = false, unique = true)
    private String suiteCode;

    /**
     * Cart Flow Suite
     */
    @Column(nullable = false)
    private String suiteName;

    /**
     * Active / Inactive
     */
    private Boolean active;

    /**
     * UI list order. Lower shows first.
     */
    private Integer sortOrder;

    @PrePersist
    public void prePersist() {

        if (suiteId == null) {
            suiteId = "TEMP";
        }
    }

    @PostPersist
    public void postPersist() {

        this.suiteId = String.format(
                "TEST_SUITE-%05d",
                this.id
        );
    }
}