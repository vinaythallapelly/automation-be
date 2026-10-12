package com.automationhub.service;

import com.automationhub.dto.RunRequest;
import com.automationhub.dto.ScheduleRequest;
import com.automationhub.dto.ScheduleResponse;
import com.automationhub.entity.ScheduledJob;
import com.automationhub.entity.TestSuite;
import com.automationhub.enums.Environment;
import com.automationhub.repository.ScheduledJobRepository;
import com.automationhub.repository.TestSuiteRepository;
import com.automationhub.schedule.CronNextRun;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ScheduleService {

    public static final String KIND_SUITE = "SUITE";

    private final ScheduledJobRepository scheduledJobRepository;
    private final TestSuiteRepository testSuiteRepository;
    private final RunService runService;
    private final ReturnProcessV4JobService returnProcessV4JobService;
    private final ExecutorService jobExecutor = Executors.newSingleThreadExecutor(thread -> {
        Thread worker = new Thread(thread, "hub-scheduler");
        worker.setDaemon(true);
        return worker;
    });

    @PostConstruct
    public void seedFailedReturnProcessJob() {
        if (scheduledJobRepository.findByJobId(ReturnProcessV4JobService.BUILTIN_JOB_ID).isPresent()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        String cron = "*/5 * * * *";
        ScheduledJob job = new ScheduledJob();
        job.setJobId(ReturnProcessV4JobService.BUILTIN_JOB_ID);
        job.setName(ReturnProcessV4JobService.DISPLAY_NAME);
        job.setSuiteId(ReturnProcessV4JobService.SUITE_CODE);
        job.setJobKind(ReturnProcessV4JobService.KIND);
        job.setTargetEnv("local");
        job.setEnvironment(Environment.UAT);
        job.setCronExpression(cron);
        job.setActive(false);
        job.setBuiltIn(true);
        job.setMaxPerRun(5);
        job.setNextRunAt(CronNextRun.next(cron, now));
        job.setCreatedAt(now);
        scheduledJobRepository.save(job);
        log.info("Seeded inactive scheduler job {}", ReturnProcessV4JobService.BUILTIN_JOB_ID);
    }

    @Transactional(readOnly = true)
    public List<ScheduleResponse> list() {
        return scheduledJobRepository.findAllByOrderByCreatedAtDesc().stream().map(this::toResponse).toList();
    }

    @Transactional
    public ScheduleResponse create(ScheduleRequest request) {
        if (!StringUtils.hasText(request.getName())) {
            throw new RuntimeException("Schedule name is required");
        }
        String kind = kindOf(request.getJobKind());
        if (KIND_SUITE.equals(kind) && !StringUtils.hasText(request.getSuiteId())) {
            throw new RuntimeException("Schedule name and suiteId are required");
        }
        String cron = StringUtils.hasText(request.getCronExpression()) ? request.getCronExpression().trim() : "0 * * * *";
        LocalDateTime now = LocalDateTime.now();
        ScheduledJob job = new ScheduledJob();
        job.setName(request.getName().trim());
        job.setJobKind(kind);
        job.setCronExpression(cron);
        job.setActive(!Boolean.FALSE.equals(request.getActive()));
        job.setNextRunAt(CronNextRun.next(cron, now));
        job.setCreatedAt(now);
        job.setMaxPerRun(request.getMaxPerRun() == null || request.getMaxPerRun() <= 0 ? 5 : request.getMaxPerRun());
        if (ReturnProcessV4JobService.KIND.equals(kind)) {
            job.setSuiteId(ReturnProcessV4JobService.SUITE_CODE);
            job.setTargetEnv(targetEnv(request.getEnvironment()));
            job.setEnvironment(parseEnvironment(request.getEnvironment()));
            job.setBuiltIn(false);
        } else {
            TestSuite suite = suite(request.getSuiteId());
            job.setSuiteId(suite.getSuiteCode());
            job.setEnvironment(parseEnvironment(request.getEnvironment()));
            job.setTargetEnv(request.getEnvironment());
        }
        ScheduledJob saved = scheduledJobRepository.save(job);
        saved.setJobId(String.format("JOB-%05d", saved.getId()));
        return toResponse(scheduledJobRepository.save(saved));
    }

    @Transactional
    public ScheduleResponse update(String jobId, ScheduleRequest request) {
        ScheduledJob job = scheduledJobRepository.findByJobId(jobId)
                .orElseThrow(() -> new RuntimeException("Schedule not found: " + jobId));
        if (StringUtils.hasText(request.getName()) && !job.isBuiltIn()) {
            job.setName(request.getName().trim());
        }
        if (StringUtils.hasText(request.getJobKind()) && !job.isBuiltIn()) {
            job.setJobKind(kindOf(request.getJobKind()));
        }
        if (ReturnProcessV4JobService.KIND.equals(kindOf(job.getJobKind()))) {
            if (StringUtils.hasText(request.getEnvironment())) {
                job.setTargetEnv(targetEnv(request.getEnvironment()));
                job.setEnvironment(parseEnvironment(request.getEnvironment()));
            }
            if (request.getMaxPerRun() != null && request.getMaxPerRun() > 0) {
                job.setMaxPerRun(request.getMaxPerRun());
            }
        } else {
            if (StringUtils.hasText(request.getSuiteId())) {
                job.setSuiteId(suite(request.getSuiteId()).getSuiteCode());
            }
            if (StringUtils.hasText(request.getEnvironment())) {
                job.setEnvironment(parseEnvironment(request.getEnvironment()));
                job.setTargetEnv(request.getEnvironment());
            }
        }
        if (StringUtils.hasText(request.getCronExpression())) {
            job.setCronExpression(request.getCronExpression().trim());
            job.setNextRunAt(CronNextRun.next(job.getCronExpression(), LocalDateTime.now()));
        }
        if (request.getActive() != null) {
            job.setActive(request.getActive());
            if (job.isActive()) {
                returnProcessV4JobService.clearStop(jobId);
                job.setNextRunAt(CronNextRun.next(job.getCronExpression(), LocalDateTime.now()));
            } else {
                returnProcessV4JobService.requestStop(jobId);
            }
        }
        return toResponse(scheduledJobRepository.saveAndFlush(job));
    }

    @Transactional
    public void delete(String jobId) {
        ScheduledJob job = scheduledJobRepository.findByJobId(jobId)
                .orElseThrow(() -> new RuntimeException("Schedule not found: " + jobId));
        if (job.isBuiltIn()) {
            throw new RuntimeException("Stop the built-in return-process-v4 job instead of deleting it");
        }
        scheduledJobRepository.delete(job);
    }

    public ScheduleResponse runNow(String jobId) {
        ScheduledJob job = scheduledJobRepository.findByJobId(jobId)
                .orElseThrow(() -> new RuntimeException("Schedule not found: " + jobId));
        LocalDateTime now = LocalDateTime.now();
        job.setLastRunAt(now);
        job.setLastResult(runningMarker(job));
        scheduledJobRepository.save(job);
        jobExecutor.execute(() -> complete(jobId));
        return toResponse(job);
    }

    public void fireDueJobs() {
        LocalDateTime now = LocalDateTime.now();
        List<ScheduledJob> due = scheduledJobRepository.findByActiveTrueAndNextRunAtLessThanEqual(now);
        for (ScheduledJob job : due) {
            ScheduledJob latest = scheduledJobRepository.findByJobId(job.getJobId()).orElse(null);
            if (latest == null || !latest.isActive()) {
                continue;
            }
            if (returnProcessV4JobService.isRunning(latest.getJobId())) {
                continue;
            }
            try {
                latest.setLastRunAt(now);
                latest.setLastResult(runningMarker(latest));
                latest.setNextRunAt(CronNextRun.next(latest.getCronExpression(), now));
            } catch (Exception e) {
                latest.setActive(false);
                latest.setLastResult("{\"status\":\"FAILED\",\"error\":\"Invalid cron\"}");
                log.warn("Scheduled job {} disabled, invalid cron: {}", latest.getJobId(), latest.getCronExpression());
                scheduledJobRepository.save(latest);
                continue;
            }
            scheduledJobRepository.save(latest);
            jobExecutor.execute(() -> complete(latest.getJobId()));
        }
    }

    private void complete(String jobId) {
        ScheduledJob snapshot = scheduledJobRepository.findByJobId(jobId).orElse(null);
        if (snapshot == null) {
            return;
        }
        String result;
        try {
            result = execute(snapshot);
        } catch (Exception e) {
            log.warn("Scheduled job {} failed to run: {}", jobId, e.getMessage());
            result = "{\"status\":\"FAILED\",\"error\":\"" + escape(e.getMessage()) + "\"}";
        }
        ScheduledJob latest = scheduledJobRepository.findByJobId(jobId).orElse(null);
        if (latest == null) {
            return;
        }
        latest.setLastResult(result);
        scheduledJobRepository.save(latest);
    }

    private String execute(ScheduledJob job) {
        if (returnProcessV4JobService.isReturnProcessJob(job)) {
            return returnProcessV4JobService.run(job);
        }
        RunRequest runRequest = new RunRequest();
        runRequest.setSuiteId(job.getSuiteId());
        runRequest.setRunMode("FULL");
        runRequest.setEnvironment(job.getEnvironment() != null ? job.getEnvironment() : Environment.UAT);
        runRequest.setCaptureScreenshots(true);
        runRequest.setCaptureVideo(true);
        runRequest.setCaptureLogs(true);
        runRequest.setTriggeredBy("scheduler");
        runService.createRun(runRequest, null);
        return "{\"status\":\"DONE\",\"detail\":\"Enqueued suite " + job.getSuiteId() + "\"}";
    }

    private String runningMarker(ScheduledJob job) {
        if (returnProcessV4JobService.isReturnProcessJob(job)) {
            return "{\"status\":\"RUNNING\",\"definition\":\"cag-return-process-v4\",\"detail\":\"Looking up ERROR return-process-v4 rows\"}";
        }
        return "{\"status\":\"RUNNING\",\"detail\":\"Enqueueing suite\"}";
    }

    private TestSuite suite(String suiteId) {
        return testSuiteRepository.findBySuiteCode(suiteId)
                .or(() -> testSuiteRepository.findBySuiteId(suiteId))
                .orElseThrow(() -> new RuntimeException("Suite not found: " + suiteId));
    }

    private Environment parseEnvironment(String value) {
        if (!StringUtils.hasText(value)) {
            return Environment.UAT;
        }
        try {
            return Environment.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (Exception e) {
            return Environment.UAT;
        }
    }

    private String targetEnv(String value) {
        if (!StringUtils.hasText(value)) {
            return "local";
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private String kindOf(String value) {
        if (ReturnProcessV4JobService.KIND.equalsIgnoreCase(value)) {
            return ReturnProcessV4JobService.KIND;
        }
        return KIND_SUITE;
    }

    private static String escape(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("\\", "\\\\").replace("\"", "'");
    }

    private ScheduleResponse toResponse(ScheduledJob job) {
        boolean returnJob = returnProcessV4JobService.isReturnProcessJob(job);
        String suiteName = returnJob
                ? HacReturnProcessService.V4_DEFINITION
                : testSuiteRepository.findBySuiteCode(job.getSuiteId())
                .or(() -> testSuiteRepository.findBySuiteId(job.getSuiteId()))
                .map(TestSuite::getSuiteName)
                .orElse(job.getSuiteId());
        String env = returnJob
                ? (StringUtils.hasText(job.getTargetEnv()) ? job.getTargetEnv() : "local")
                : (job.getEnvironment() != null ? job.getEnvironment().name() : "UAT");
        return ScheduleResponse.builder()
                .jobId(job.getJobId())
                .name(job.getName())
                .suiteId(job.getSuiteId())
                .suiteName(suiteName)
                .jobKind(returnJob ? ReturnProcessV4JobService.KIND : KIND_SUITE)
                .environment(env)
                .cronExpression(job.getCronExpression())
                .active(job.isActive())
                .builtIn(job.isBuiltIn())
                .maxPerRun(job.getMaxPerRun())
                .lastResult(job.getLastResult())
                .lastRunAt(job.getLastRunAt())
                .nextRunAt(job.getNextRunAt())
                .createdAt(job.getCreatedAt())
                .build();
    }
}
