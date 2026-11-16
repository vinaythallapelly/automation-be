package com.automationhub.service;

import com.automationhub.dto.EnvironmentUpdateRequest;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Component
public class EnvironmentOverrideStore {

    private final ObjectMapper objectMapper;
    private final Path file;
    private final Object lock = new Object();

    @Autowired
    public EnvironmentOverrideStore(ObjectMapper objectMapper) {
        this(objectMapper, Paths.get("artifacts", "environments", "overrides.json"));
    }

    EnvironmentOverrideStore(ObjectMapper objectMapper, Path file) {
        this.objectMapper = objectMapper;
        this.file = file;
    }

    public Map<String, Override> load() {
        synchronized (lock) {
            return read();
        }
    }

    public Override get(String id) {
        if (!StringUtils.hasText(id)) {
            return null;
        }
        return load().get(id.trim().toLowerCase());
    }

    public Override save(String id, EnvironmentUpdateRequest request) {
        return save(id, request, false);
    }

    public Override saveCustom(String id, EnvironmentUpdateRequest request) {
        return save(id, request, true);
    }

    private Override save(String id, EnvironmentUpdateRequest request, boolean custom) {
        if (!StringUtils.hasText(id)) {
            throw new IllegalArgumentException("Environment id is required.");
        }
        String key = id.trim().toLowerCase();
        synchronized (lock) {
            Map<String, Override> all = read();
            Override row = all.getOrDefault(key, new Override());
            row.setName(trim(request.getName(), row.getName()));
            row.setDescription(trim(request.getDescription(), row.getDescription()));
            row.setStorefrontUrl(trim(request.getBaseUrl(), row.getStorefrontUrl()));
            row.setHacUrl(trim(request.getHacUrl(), row.getHacUrl()));
            row.setBackofficeUrl(trim(request.getBackofficeUrl(), row.getBackofficeUrl()));
            row.setCommerceUrl(trim(request.getCommerceUrl(), row.getCommerceUrl()));
            if (custom || Boolean.TRUE.equals(row.getCustom())) {
                row.setCustom(true);
            }
            all.put(key, row);
            write(all);
            return row;
        }
    }

    private Map<String, Override> read() {
        try {
            if (Files.exists(file)) {
                Map<String, Override> rows = objectMapper.readValue(file.toFile(), new TypeReference<>() { });
                return rows == null ? new LinkedHashMap<>() : new LinkedHashMap<>(rows);
            }
        } catch (Exception ex) {
            log.warn("Could not read environment overrides: {}", ex.getMessage());
        }
        return new LinkedHashMap<>();
    }

    private void write(Map<String, Override> rows) {
        try {
            Files.createDirectories(file.getParent());
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), rows);
        } catch (Exception ex) {
            log.warn("Could not write environment overrides: {}", ex.getMessage());
        }
    }

    private static String trim(String value, String fallback) {
        if (!StringUtils.hasText(value)) {
            return fallback;
        }
        return value.trim();
    }

    @Getter
    @Setter
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    public static class Override {
        private String name;
        private String description;
        private String storefrontUrl;
        private String hacUrl;
        private String backofficeUrl;
        private String commerceUrl;
        private Boolean custom;
    }
}
