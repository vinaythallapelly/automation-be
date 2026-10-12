package com.automationhub.event;

import com.automationhub.service.RunExecutorService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class RunExecutionListener {

    private static final Logger LOG = LoggerFactory.getLogger(RunExecutionListener.class);

    private final RunExecutorService executorService;

    @Async("taskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void handleRunCreated(RunCreatedEvent event) {
        LOG.info("Starting execution for run db id {}", event.getRunDbId());
        executorService.execute(event.getRunDbId());
    }
}
