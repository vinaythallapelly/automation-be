package com.automationhub.automation.schedule;

import java.time.LocalDateTime;

public final class CronNextRun {

    private CronNextRun() {
    }

    public static LocalDateTime next(String cron, LocalDateTime from) {
        String[] parts = cron == null ? new String[0] : cron.trim().split("\\s+");
        if (parts.length == 6) {
            LocalDateTime cursor = from.plusSeconds(1).withNano(0);
            for (int i = 0; i < 60 * 60 * 24 * 8; i++) {
                if (matchesSeconds(cursor, parts)) {
                    return cursor;
                }
                cursor = cursor.plusSeconds(1);
            }
            throw new IllegalArgumentException("No next run within 8 days for cron: " + cron);
        }
        if (parts.length != 5) {
            throw new IllegalArgumentException("Cron must have 5 or 6 fields: " + cron);
        }
        LocalDateTime cursor = from.plusMinutes(1).withSecond(0).withNano(0);
        for (int i = 0; i < 60 * 24 * 8; i++) {
            if (matches(cursor, parts)) {
                return cursor;
            }
            cursor = cursor.plusMinutes(1);
        }
        throw new IllegalArgumentException("No next run within 8 days for cron: " + cron);
    }

    static boolean matches(LocalDateTime time, String[] parts) {
        return fieldMatches(parts[0], time.getMinute())
                && fieldMatches(parts[1], time.getHour())
                && fieldMatches(parts[2], time.getDayOfMonth())
                && fieldMatches(parts[3], time.getMonthValue())
                && weekdayMatches(parts[4], time.getDayOfWeek().getValue());
    }

    static boolean matchesSeconds(LocalDateTime time, String[] parts) {
        return fieldMatches(parts[0], time.getSecond())
                && fieldMatches(parts[1], time.getMinute())
                && fieldMatches(parts[2], time.getHour())
                && fieldMatches(parts[3], time.getDayOfMonth())
                && fieldMatches(parts[4], time.getMonthValue())
                && weekdayMatches(parts[5], time.getDayOfWeek().getValue());
    }

    static boolean fieldMatches(String field, int value) {
        if ("*".equals(field)) {
            return true;
        }
        if (field.startsWith("*/")) {
            int step = Integer.parseInt(field.substring(2));
            return step > 0 && value % step == 0;
        }
        return Integer.parseInt(field) == value;
    }

    static boolean weekdayMatches(String field, int isoDay) {
        if ("*".equals(field)) {
            return true;
        }
        int cronDay = isoDay % 7;
        if (field.startsWith("*/")) {
            int step = Integer.parseInt(field.substring(2));
            return step > 0 && cronDay % step == 0;
        }
        return Integer.parseInt(field) == cronDay || Integer.parseInt(field) == isoDay;
    }
}
