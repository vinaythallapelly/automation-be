package com.automationhub.service;

import com.automationhub.dto.HacFilePayload;
import com.automationhub.dto.OrderFileHistoryEntry;
import com.automationhub.dto.OrderFileHistoryList;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Component
public class OrderFileHistoryStore {

    public static final int CAP_PER_KIND = 100;

    private final ObjectMapper objectMapper;
    private final Path root;
    private final Object lock = new Object();

    @Autowired
    public OrderFileHistoryStore(ObjectMapper objectMapper) {
        this(objectMapper, Paths.get("artifacts", "order-files"));
    }

    OrderFileHistoryStore(ObjectMapper objectMapper, Path root) {
        this.objectMapper = objectMapper;
        this.root = root;
    }

    public List<OrderFileHistoryEntry> append(String orderCode, String env, boolean generate, List<HacFilePayload> files) {
        if (files == null || files.isEmpty()) {
            return List.of();
        }
        String runId = newId();
        String createdAt = Instant.now().toString();
        String order = StringUtils.hasText(orderCode) ? orderCode.trim() : "daterange";
        String environment = StringUtils.hasText(env) ? env.trim().toLowerCase(Locale.ROOT) : "local";
        synchronized (lock) {
            List<OrderFileHistoryEntry> index = loadIndex();
            List<OrderFileHistoryEntry> added = new ArrayList<>();
            for (HacFilePayload file : files) {
                if (file == null) {
                    continue;
                }
                OrderFileHistoryEntry entry = new OrderFileHistoryEntry();
                entry.setId(newId());
                entry.setRunId(runId);
                entry.setOrderCode(order);
                entry.setEnv(environment);
                entry.setKind(blankTo(file.getKind(), "file"));
                entry.setBucket(bucket(file));
                entry.setS3Bucket(file.getS3Bucket());
                entry.setS3Folder(file.getS3Folder());
                entry.setS3Key(file.getS3Key());
                entry.setS3Endpoint(file.getS3Endpoint());
                entry.setName(blankTo(file.getName(), entry.getKind()));
                entry.setS3(file.getS3());
                entry.setTruncated(file.isTruncated());
                entry.setExistsOnS3(file.isExistsOnS3());
                entry.setGenerate(generate);
                entry.setCreatedAt(createdAt);
                entry.setBytes(file.getBytes() > 0 ? file.getBytes() : contentBytes(file.getContent()));
                entry.setContent(file.getContent());
                writeBody(entry);
                OrderFileHistoryEntry listed = copyWithoutContent(entry);
                index.add(0, listed);
                added.add(listed);
            }
            evict(index);
            saveIndex(index);
            return added;
        }
    }

    public OrderFileHistoryList list() {
        synchronized (lock) {
            List<OrderFileHistoryEntry> files = loadIndex();
            Map<String, Integer> counts = new LinkedHashMap<>();
            for (OrderFileHistoryEntry file : files) {
                String bucket = blankTo(file.getBucket(), "file");
                counts.put(bucket, counts.getOrDefault(bucket, 0) + 1);
            }
            return OrderFileHistoryList.builder()
                    .cap(CAP_PER_KIND)
                    .counts(counts)
                    .files(files)
                    .build();
        }
    }

    public Optional<OrderFileHistoryEntry> get(String id) {
        if (!StringUtils.hasText(id)) {
            return Optional.empty();
        }
        synchronized (lock) {
            Optional<OrderFileHistoryEntry> listed = loadIndex().stream()
                    .filter(file -> id.equals(file.getId()))
                    .findFirst();
            if (listed.isEmpty()) {
                return Optional.empty();
            }
            OrderFileHistoryEntry entry = listed.get();
            try {
                Path body = bodyPath(id);
                if (Files.exists(body)) {
                    OrderFileHistoryEntry stored = objectMapper.readValue(body.toFile(), OrderFileHistoryEntry.class);
                    if (stored != null && stored.getContent() != null) {
                        entry.setContent(stored.getContent());
                    }
                }
            } catch (Exception ex) {
                log.warn("Could not read order-file body {}: {}", id, ex.getMessage());
            }
            return Optional.of(entry);
        }
    }

    public boolean delete(String id) {
        if (!StringUtils.hasText(id)) {
            return false;
        }
        synchronized (lock) {
            List<OrderFileHistoryEntry> index = loadIndex();
            boolean removed = index.removeIf(file -> id.equals(file.getId()));
            if (removed) {
                deleteBody(id);
                saveIndex(index);
            }
            return removed;
        }
    }

    public int clear() {
        synchronized (lock) {
            List<OrderFileHistoryEntry> index = loadIndex();
            int count = index.size();
            for (OrderFileHistoryEntry file : index) {
                deleteBody(file.getId());
            }
            saveIndex(List.of());
            return count;
        }
    }

    static String bucket(HacFilePayload file) {
        String blob = ((file.getKind() == null ? "" : file.getKind()) + " "
                + (file.getName() == null ? "" : file.getName()) + " "
                + (file.getS3() == null ? "" : file.getS3())).toUpperCase(Locale.ROOT);
        if (blob.contains("MERCHANT")) {
            return "merchant";
        }
        if (blob.contains("MASTER")) {
            return "master";
        }
        if (blob.contains("CUSTOMER")) {
            return "customer";
        }
        if (blob.contains("SHOP")) {
            return "shoptogether";
        }
        boolean refund = blob.contains("REFUND") || blob.contains("RETURN") || blob.contains("CANCEL");
        if (blob.contains("XML")) {
            return refund ? "refundxml" : "xml";
        }
        if (blob.contains("CDI") || blob.contains("CSV")) {
            return refund ? "refundcdi" : "cdi";
        }
        return refund ? "refundtxt" : "txt";
    }

    private void evict(List<OrderFileHistoryEntry> index) {
        Map<String, Integer> seen = new LinkedHashMap<>();
        List<OrderFileHistoryEntry> drop = new ArrayList<>();
        for (OrderFileHistoryEntry file : index) {
            String bucket = blankTo(file.getBucket(), "file");
            int count = seen.getOrDefault(bucket, 0) + 1;
            seen.put(bucket, count);
            if (count > CAP_PER_KIND) {
                drop.add(file);
            }
        }
        for (OrderFileHistoryEntry file : drop) {
            index.remove(file);
            deleteBody(file.getId());
        }
    }

    private List<OrderFileHistoryEntry> loadIndex() {
        try {
            Path file = indexPath();
            if (Files.exists(file)) {
                List<OrderFileHistoryEntry> rows = objectMapper.readValue(file.toFile(), new TypeReference<>() { });
                return rows == null ? new ArrayList<>() : rows;
            }
        } catch (Exception ex) {
            log.warn("Could not read order-file history: {}", ex.getMessage());
        }
        return new ArrayList<>();
    }

    private void saveIndex(List<OrderFileHistoryEntry> index) {
        try {
            Files.createDirectories(root);
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(indexPath().toFile(), index);
        } catch (Exception ex) {
            log.warn("Could not write order-file history: {}", ex.getMessage());
        }
    }

    private void writeBody(OrderFileHistoryEntry entry) {
        try {
            Files.createDirectories(bodiesDir());
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(bodyPath(entry.getId()).toFile(), entry);
        } catch (Exception ex) {
            log.warn("Could not write order-file body {}: {}", entry.getId(), ex.getMessage());
        }
        entry.setContent(null);
    }

    private void deleteBody(String id) {
        try {
            Files.deleteIfExists(bodyPath(id));
        } catch (Exception ex) {
            log.warn("Could not delete order-file body {}: {}", id, ex.getMessage());
        }
    }

    private OrderFileHistoryEntry copyWithoutContent(OrderFileHistoryEntry source) {
        OrderFileHistoryEntry copy = new OrderFileHistoryEntry();
        copy.setId(source.getId());
        copy.setRunId(source.getRunId());
        copy.setOrderCode(source.getOrderCode());
        copy.setEnv(source.getEnv());
        copy.setKind(source.getKind());
        copy.setBucket(source.getBucket());
        copy.setS3Bucket(source.getS3Bucket());
        copy.setS3Folder(source.getS3Folder());
        copy.setS3Key(source.getS3Key());
        copy.setS3Endpoint(source.getS3Endpoint());
        copy.setName(source.getName());
        copy.setS3(source.getS3());
        copy.setTruncated(source.isTruncated());
        copy.setExistsOnS3(source.isExistsOnS3());
        copy.setGenerate(source.isGenerate());
        copy.setCreatedAt(source.getCreatedAt());
        copy.setBytes(source.getBytes());
        return copy;
    }

    private Path indexPath() {
        return root.resolve("index.json");
    }

    private Path bodiesDir() {
        return root.resolve("bodies");
    }

    private Path bodyPath(String id) {
        return bodiesDir().resolve(id + ".json");
    }

    private static String newId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    private static String blankTo(String value, String fallback) {
        return StringUtils.hasText(value) ? value.trim() : fallback;
    }

    private static int contentBytes(String content) {
        if (content == null) {
            return 0;
        }
        return content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
    }
}
