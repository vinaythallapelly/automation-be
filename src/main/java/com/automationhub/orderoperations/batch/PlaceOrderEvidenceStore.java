package com.automationhub.orderoperations.batch;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import lombok.extern.slf4j.Slf4j;

import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Slf4j
@Component
public class PlaceOrderEvidenceStore {

    private static final int HISTORY_CAP = 200;

    private final ObjectMapper objectMapper;
    private final Path root;
    private final Object lock = new Object();
    private final Set<String> discarded = ConcurrentHashMap.newKeySet();

    @Autowired
    public PlaceOrderEvidenceStore(ObjectMapper objectMapper) {
        this(objectMapper, Paths.get("artifacts"));
    }

    PlaceOrderEvidenceStore(ObjectMapper objectMapper, Path root) {
        this.objectMapper = objectMapper;
        this.root = root;
    }

    public Path jobDir(String jobId) {
        return root.resolve("logs").resolve(jobId);
    }

    public void write(PlaceOrderModels.BatchStatus job) {
        if (job == null || !StringUtils.hasText(job.getJobId()) || discarded.contains(job.getJobId())) {
            return;
        }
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
            payload.put("recipe", job.getRecipe());
            Path file = dir.resolve("evidence.json");
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), payload);
            job.setEvidencePath(file.toString().replace('\\', '/'));
            writeRecipe(job.getJobId(), job.getRecipe());
            upsertHistory(summarize(job));
        } catch (Exception ex) {
            log.warn("Could not write place-order evidence for {}: {}", job.getJobId(), ex.getMessage());
        }
    }

    public Optional<PlaceOrderModels.BatchStatus> load(String jobId) {
        if (!StringUtils.hasText(jobId)) {
            return Optional.empty();
        }
        Path file = jobDir(jobId.trim()).resolve("evidence.json");
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        try {
            PlaceOrderModels.BatchStatus job = objectMapper.readValue(file.toFile(), PlaceOrderModels.BatchStatus.class);
            if (job.getRecipe() == null) {
                loadRecipe(jobId).ifPresent(job::setRecipe);
            }
            return Optional.of(job);
        } catch (Exception ex) {
            log.warn("Could not read place-order evidence for {}: {}", jobId, ex.getMessage());
            return Optional.empty();
        }
    }

    public List<PlaceOrderModels.JobSummary> list() {
        synchronized (lock) {
            Map<String, PlaceOrderModels.JobSummary> byId = new LinkedHashMap<>();
            for (PlaceOrderModels.JobSummary row : scanEvidence()) {
                byId.put(row.getJobId(), row);
            }
            for (PlaceOrderModels.JobSummary row : readHistoryFile()) {
                if (row != null && StringUtils.hasText(row.getJobId())) {
                    byId.put(row.getJobId(), row);
                }
            }
            List<PlaceOrderModels.JobSummary> rows = new ArrayList<>(byId.values());
            rows.sort(Comparator.comparing(PlaceOrderModels.JobSummary::getStartedAt, Comparator.nullsLast(Comparator.reverseOrder())));
            if (rows.size() > HISTORY_CAP) {
                rows = new ArrayList<>(rows.subList(0, HISTORY_CAP));
            }
            for (PlaceOrderModels.JobSummary row : rows) {
                if (!row.isCanRerun() && PlaceOrderRecipe.canRerun(loadRecipe(row.getJobId()).orElse(null))) {
                    row.setCanRerun(true);
                }
            }
            writeHistoryFile(rows);
            return rows;
        }
    }

    public Optional<PlaceOrderModels.BatchRequest> loadRecipe(String jobId) {
        if (!StringUtils.hasText(jobId)) {
            return Optional.empty();
        }
        Path file = jobDir(jobId.trim()).resolve("recipe.json");
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        try {
            PlaceOrderModels.BatchRequest recipe = objectMapper.readValue(file.toFile(), PlaceOrderModels.BatchRequest.class);
            return PlaceOrderRecipe.canRerun(recipe) ? Optional.of(recipe) : Optional.empty();
        } catch (Exception ex) {
            log.warn("Could not read place-order recipe for {}: {}", jobId, ex.getMessage());
            return Optional.empty();
        }
    }

    public void delete(String jobId) {
        if (!StringUtils.hasText(jobId)) {
            return;
        }
        discarded.add(jobId.trim());
        synchronized (lock) {
            deleteTree(jobDir(jobId.trim()));
            List<PlaceOrderModels.JobSummary> rows = readHistoryFile();
            rows.removeIf(item -> jobId.trim().equals(item.getJobId()));
            writeHistoryFile(rows);
        }
    }

    public int clear() {
        synchronized (lock) {
            int removed = 0;
            Path logs = root.resolve("logs");
            if (Files.isDirectory(logs)) {
                try (DirectoryStream<Path> stream = Files.newDirectoryStream(logs, "po-*")) {
                    for (Path dir : stream) {
                        discarded.add(dir.getFileName().toString());
                        deleteTree(dir);
                        removed++;
                    }
                } catch (Exception ex) {
                    log.warn("Could not clear place-order logs: {}", ex.getMessage());
                }
            }
            writeHistoryFile(new ArrayList<>());
            return removed;
        }
    }

    static PlaceOrderModels.JobSummary summarize(PlaceOrderModels.BatchStatus job) {
        PlaceOrderModels.JobSummary summary = new PlaceOrderModels.JobSummary();
        summary.setJobId(job.getJobId());
        summary.setStatus(job.getStatus());
        summary.setEnv(job.getEnv());
        summary.setOrderCount(job.getOrderCount());
        summary.setWorkerCount(job.getWorkerCount());
        summary.setCompleted(job.getCompleted());
        summary.setFailed(job.getFailed());
        summary.setStartedAt(job.getStartedAt());
        summary.setFinishedAt(job.getFinishedAt());
        summary.setMessage(job.getMessage());
        List<String> emails = new ArrayList<>();
        List<String> orderCodes = new ArrayList<>();
        if (job.getSessions() != null) {
            for (PlaceOrderModels.SessionStatus session : job.getSessions()) {
                if (StringUtils.hasText(session.getEmail()) && emails.stream().noneMatch(item -> item.equalsIgnoreCase(session.getEmail()))) {
                    emails.add(session.getEmail());
                }
                if (StringUtils.hasText(session.getOrderCode()) && !orderCodes.contains(session.getOrderCode())) {
                    orderCodes.add(session.getOrderCode());
                }
            }
        }
        summary.setEmails(emails);
        summary.setOrderCodes(orderCodes);
        summary.setCanRerun(PlaceOrderRecipe.canRerun(job.getRecipe()));
        return summary;
    }

    private void writeRecipe(String jobId, PlaceOrderModels.BatchRequest recipe) {
        if (!PlaceOrderRecipe.canRerun(recipe)) {
            return;
        }
        try {
            Path dir = jobDir(jobId);
            Files.createDirectories(dir);
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(dir.resolve("recipe.json").toFile(), recipe);
        } catch (Exception ex) {
            log.warn("Could not write place-order recipe for {}: {}", jobId, ex.getMessage());
        }
    }

    private void deleteTree(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (Exception ignored) {
                    // best-effort cleanup
                }
            });
        } catch (Exception ex) {
            log.warn("Could not delete {}: {}", dir, ex.getMessage());
        }
    }

    private void upsertHistory(PlaceOrderModels.JobSummary summary) {
        synchronized (lock) {
            List<PlaceOrderModels.JobSummary> rows = readHistoryFile();
            rows.removeIf(item -> summary.getJobId().equals(item.getJobId()));
            rows.add(0, summary);
            if (rows.size() > HISTORY_CAP) {
                rows = new ArrayList<>(rows.subList(0, HISTORY_CAP));
            }
            writeHistoryFile(rows);
        }
    }

    private Path historyFile() {
        return root.resolve("place-order").resolve("history.json");
    }

    private List<PlaceOrderModels.JobSummary> readHistoryFile() {
        Path file = historyFile();
        if (!Files.exists(file)) {
            return new ArrayList<>();
        }
        try {
            List<PlaceOrderModels.JobSummary> rows = objectMapper.readValue(file.toFile(), new TypeReference<>() {
            });
            return rows == null ? new ArrayList<>() : new ArrayList<>(rows);
        } catch (Exception ex) {
            log.warn("Could not read place-order history: {}", ex.getMessage());
            return new ArrayList<>();
        }
    }

    private void writeHistoryFile(List<PlaceOrderModels.JobSummary> rows) {
        try {
            Files.createDirectories(historyFile().getParent());
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(historyFile().toFile(), rows);
        } catch (Exception ex) {
            log.warn("Could not write place-order history: {}", ex.getMessage());
        }
    }

    private List<PlaceOrderModels.JobSummary> scanEvidence() {
        Path logs = root.resolve("logs");
        if (!Files.isDirectory(logs)) {
            return new ArrayList<>();
        }
        List<PlaceOrderModels.JobSummary> rows = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(logs, "po-*")) {
            for (Path dir : stream) {
                load(dir.getFileName().toString()).map(PlaceOrderEvidenceStore::summarize).ifPresent(rows::add);
            }
        } catch (Exception ex) {
            log.warn("Could not scan place-order logs: {}", ex.getMessage());
        }
        return rows.stream()
                .sorted(Comparator.comparing(PlaceOrderModels.JobSummary::getStartedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toCollection(ArrayList::new));
    }
}
