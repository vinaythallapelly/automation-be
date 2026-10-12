package com.automationhub.placeorder;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class PlaceOrderEvidenceStore {

    private final ObjectMapper objectMapper;

    public Path jobDir(String jobId) {
        return Paths.get("artifacts", "logs", jobId);
    }

    public void write(PlaceOrderModels.BatchStatus job) {
        try {
            Path dir = jobDir(job.getJobId());
            Files.createDirectories(dir);
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("jobId", job.getJobId());
            payload.put("status", job.getStatus());
            payload.put("env", job.getEnv());
            payload.put("headless", job.isHeadless());
            payload.put("orderCount", job.getOrderCount());
            payload.put("consignmentCount", job.getConsignmentCount());
            payload.put("productCount", job.getProductCount());
            payload.put("workerCount", job.getWorkerCount());
            payload.put("completed", job.getCompleted());
            payload.put("failed", job.getFailed());
            payload.put("startedAt", job.getStartedAt());
            payload.put("finishedAt", job.getFinishedAt());
            payload.put("message", job.getMessage());
            payload.put("screenshots", job.getScreenshots());
            payload.put("sessions", job.getSessions());
            payload.put("evidence", job.getEvidence());
            Path file = dir.resolve("evidence.json");
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), payload);
            job.setEvidencePath(file.toString().replace('\\', '/'));
        } catch (Exception ex) {
            log.warn("Could not write place-order evidence for {}: {}", job.getJobId(), ex.getMessage());
        }
    }
}
