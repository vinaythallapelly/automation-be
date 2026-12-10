package com.automationhub.event;

import com.automationhub.service.RunExecutorService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class RunExecutionListener {

    private final RunExecutorService executorService;

    @Async("taskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void handleRunCreated(RunCreatedEvent event) {
        executorService.execute(event.getRunDbId());
    }
}
