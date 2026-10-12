package com.automationhub.entity;

import com.automationhub.enums.Environment;
import com.automationhub.enums.RunStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "test_runs")
@Getter
@Setter
public class TestRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String runId;

    private String suiteId;

    private String runMode;

    private RunStatus status;

    private Integer progress;

    private LocalDateTime startedAt;

    private LocalDateTime finishedAt;

    private Environment environment;

    private String triggeredBy;

    /**
     * Storefront shopper creds
     */
    private String storefrontUsername;

    private String storefrontPassword;

    private String httpBasicUser;

    private String httpBasicPassword;

    private String hacUsername;

    private String hacPassword;

    private String backofficeUsername;

    private String backofficePassword;

    /**
     * Evidence strategy
     */
    private boolean captureScreenshots;

    private boolean captureVideo;

    private boolean captureLogs;

    /**
     * How many BCRS Yes base products to verify on PLP. Default 1, max 25.
     */
    private Integer bcrsProductCount;

    private String bcrsMpNumbers;

    private String locale;

    private String cartOperations;

    private Integer cartAddQty;

    private Integer cartIncreaseQty;

    private Integer cartDecreaseQty;

    private String cartCollection;

    private Boolean cartPlaceOrder;

    @PrePersist
    public void prePersist() {

        if (runId == null) {
            runId = "TEMP";
        }

        if (status == null) {
            status = RunStatus.QUEUED;
        }

        if (progress == null) {
            progress = 0;
        }

        if (startedAt == null) {
            startedAt = LocalDateTime.now();
        }
    }

    @PostPersist
    public void postPersist() {
        this.runId = String.format(
                "RUN-%05d",
                this.id
        );
    }
}