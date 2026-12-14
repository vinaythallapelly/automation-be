package com.automationhub.automation.schedule;

import com.automationhub.orderoperations.process.HacReturnProcessService;

import com.automationhub.orderoperations.process.HacReturnProcessRequest;
import com.automationhub.orderoperations.process.HacReturnProcessResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReturnProcessV4JobService {

    public static final String KIND = "RETURN_PROCESS_V4";
    public static final String SUITE_CODE = "return-process-v4";
    public static final String BUILTIN_JOB_ID = "JOB-RETURN-V4";
    public static final String DISPLAY_NAME = "Failed return-process-v4 next action";

    private final HacReturnProcessService hacReturnProcessService;
    private final ScheduledJobRepository scheduledJobRepository;
    private final ObjectMapper objectMapper;

    private final ConcurrentHashMap<String, Boolean> running = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Boolean> stopRequested = new ConcurrentHashMap<>();

    public boolean isReturnProcessJob(ScheduledJob job) {
        return job != null && KIND.equalsIgnoreCase(blankToSuite(job.getJobKind()));
    }

    public boolean isRunning(String jobId) {
        return jobId != null && running.containsKey(jobId);
    }

    public void requestStop(String jobId) {
        if (StringUtils.hasText(jobId)) {
            stopRequested.put(jobId, Boolean.TRUE);
        }
    }

    public void clearStop(String jobId) {
        if (StringUtils.hasText(jobId)) {
            stopRequested.remove(jobId);
        }
    }

    public String run(ScheduledJob job) {
        String jobId = job.getJobId();
        if (running.putIfAbsent(jobId, Boolean.TRUE) != null) {
            return json(Map.of(
                    "status", "SKIPPED",
                    "error", "Already running"
            ));
        }
        try {
            return execute(job);
        } finally {
            running.remove(jobId);
        }
    }

    private String execute(ScheduledJob job) {
        String env = StringUtils.hasText(job.getTargetEnv())
                ? job.getTargetEnv().trim().toLowerCase(Locale.ROOT)
                : "local";
        int max = job.getMaxPerRun() == null || job.getMaxPerRun() <= 0
                ? 5
                : Math.min(job.getMaxPerRun(), 20);

        HacReturnProcessRequest lookup = new HacReturnProcessRequest();
        lookup.setEnv(env);
        lookup.setHeadless(true);
        lookup.setMaxResults(40);

        HacReturnProcessResponse listed = hacReturnProcessService.listFailed(lookup);
        if (shouldStop(job.getJobId(), job.isActive())) {
            return json(Map.of(
                    "status", "STOPPED",
                    "env", env,
                    "definition", HacReturnProcessService.V4_DEFINITION,
                    "stopped", true,
                    "error", "Stopped from Scheduler"
            ));
        }
        if (!listed.isOk()) {
            return json(Map.of(
                    "status", "FAILED",
                    "env", env,
                    "definition", HacReturnProcessService.V4_DEFINITION,
                    "error", listed.getError() == null ? "Failed v4 lookup returned empty" : listed.getError()
            ));
        }

        List<Map<String, Object>> rows = failedV4(listed.getSnapshot());
        List<Map<String, Object>> items = new ArrayList<>();
        int started = 0;
        int skipped = 0;
        int failed = 0;
        boolean stopped = false;

        boolean stopOnDeactivate = job.isActive();
        int limit = Math.min(max, rows.size());
        for (int i = 0; i < limit; i++) {
            if (shouldStop(job.getJobId(), stopOnDeactivate)) {
                stopped = true;
                break;
            }
            Map<String, Object> row = rows.get(i);
            String processCode = text(row.get("processCode"));
            String lastAction = text(row.get("lastActionId"));
            List<String> current = stringList(row.get("currentNodes"));
            String next = hacReturnProcessService.nextActionAfterFailure(lastAction, current);
            if (!StringUtils.hasText(processCode) || !StringUtils.hasText(next)) {
                skipped++;
                items.add(item(processCode, lastAction, next, "SKIPPED",
                        "No next v4 action after " + (StringUtils.hasText(lastAction) ? lastAction : "unknown node")));
                continue;
            }
            HacReturnProcessRequest restart = new HacReturnProcessRequest();
            restart.setEnv(env);
            restart.setHeadless(true);
            restart.setProcessCode(processCode);
            restart.setActionId(next);
            HacReturnProcessResponse result = hacReturnProcessService.restart(restart);
            Map<String, Object> snap = result.getSnapshot() == null ? Map.of() : result.getSnapshot();
            if (result.isOk()) {
                started++;
                items.add(item(processCode, lastAction, next, "STARTED",
                        text(snap.get("stateBefore")) + " → " + text(snap.get("stateAfter"))));
            } else {
                failed++;
                items.add(item(processCode, lastAction, next, "FAILED",
                        result.getError() == null ? "Restart failed" : result.getError()));
            }
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("status", stopped ? "STOPPED" : (failed > 0 && started == 0 ? "FAILED" : "DONE"));
        summary.put("env", env);
        summary.put("definition", HacReturnProcessService.V4_DEFINITION);
        summary.put("found", rows.size());
        summary.put("started", started);
        summary.put("skipped", skipped);
        summary.put("failed", failed);
        summary.put("stopped", stopped);
        summary.put("items", items);
        if (stopped) {
            summary.put("error", "Stopped from Scheduler before every failed process was advanced");
        }
        return json(summary);
    }

    private boolean shouldStop(String jobId, boolean honorInactive) {
        if (Boolean.TRUE.equals(stopRequested.get(jobId))) {
            return true;
        }
        return honorInactive && !stillActive(jobId);
    }

    private boolean stillActive(String jobId) {
        return scheduledJobRepository.findByJobId(jobId)
                .map(ScheduledJob::isActive)
                .orElse(false);
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> failedV4(Map<String, Object> snapshot) {
        if (snapshot == null || snapshot.get("processes") == null) {
            return List.of();
        }
        Object raw = snapshot.get("processes");
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object row : list) {
            if (!(row instanceof Map<?, ?> map)) {
                continue;
            }
            Map<String, Object> process = (Map<String, Object>) map;
            String definition = text(process.get("definition"));
            String state = text(process.get("state")).toUpperCase(Locale.ROOT);
            if (!HacReturnProcessService.V4_DEFINITION.equalsIgnoreCase(definition)) {
                continue;
            }
            if (!"ERROR".equals(state)) {
                continue;
            }
            out.add(process);
        }
        return out;
    }

    private static Map<String, Object> item(String processCode, String from, String next, String status, String detail) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("processCode", processCode);
        item.put("from", from);
        item.put("next", next);
        item.put("status", status);
        item.put("detail", detail);
        return item;
    }

    @SuppressWarnings("unchecked")
    private static List<String> stringList(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (Object value : list) {
            if (value != null && StringUtils.hasText(String.valueOf(value))) {
                out.add(String.valueOf(value));
            }
        }
        return out;
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static String blankToSuite(String jobKind) {
        return StringUtils.hasText(jobKind) ? jobKind.trim() : "SUITE";
    }

    private String json(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception exception) {
            log.warn("Could not serialize return-process scheduler result: {}", exception.getMessage());
            return "{\"status\":\"FAILED\",\"error\":\"Could not serialize result\"}";
        }
    }
}
