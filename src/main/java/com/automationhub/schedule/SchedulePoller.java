package com.automationhub.schedule;

import com.automationhub.service.ScheduleService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class SchedulePoller {

    private final ScheduleService scheduleService;

    @Scheduled(initialDelay = 20000, fixedDelay = 5000)
    public void fireDueJobs() {
        scheduleService.fireDueJobs();
    }
}
