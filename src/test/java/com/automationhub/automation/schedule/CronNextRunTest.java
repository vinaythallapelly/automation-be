package com.automationhub.automation.schedule;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CronNextRunTest {

    @Test
    void nextFiveMinutesLandsOnStep() {
        LocalDateTime from = LocalDateTime.of(2026, 9, 20, 19, 31, 12);
        LocalDateTime next = CronNextRun.next("*/5 * * * *", from);
        assertEquals(LocalDateTime.of(2026, 9, 20, 19, 35, 0), next);
    }

    @Test
    void hourlyUsesNextHour() {
        LocalDateTime from = LocalDateTime.of(2026, 9, 20, 19, 10, 0);
        LocalDateTime next = CronNextRun.next("0 * * * *", from);
        assertEquals(LocalDateTime.of(2026, 9, 20, 20, 0, 0), next);
    }

    @Test
    void nightlyTwoAmRollsToTomorrow() {
        LocalDateTime from = LocalDateTime.of(2026, 9, 20, 3, 0, 0);
        LocalDateTime next = CronNextRun.next("0 2 * * *", from);
        assertEquals(LocalDateTime.of(2026, 9, 21, 2, 0, 0), next);
        assertTrue(next.isAfter(from));
    }

    @Test
    void everyMinuteUsesNextMinute() {
        LocalDateTime from = LocalDateTime.of(2026, 9, 20, 19, 31, 12);
        LocalDateTime next = CronNextRun.next("* * * * *", from);
        assertEquals(LocalDateTime.of(2026, 9, 20, 19, 32, 0), next);
    }

    @Test
    void everyThirtySecondsUsesSixFieldCron() {
        LocalDateTime from = LocalDateTime.of(2026, 9, 20, 19, 31, 12);
        LocalDateTime next = CronNextRun.next("*/30 * * * * *", from);
        assertEquals(LocalDateTime.of(2026, 9, 20, 19, 31, 30), next);
        LocalDateTime afterThirty = CronNextRun.next("*/30 * * * * *", next);
        assertEquals(LocalDateTime.of(2026, 9, 20, 19, 32, 0), afterThirty);
    }
}
