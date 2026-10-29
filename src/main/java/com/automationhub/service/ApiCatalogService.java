package com.automationhub.service;

import com.automationhub.dto.catalog.ApiCatalogFile;
import com.automationhub.dto.catalog.CatalogCollection;
import com.automationhub.dto.catalog.CatalogEnvironment;
import com.automationhub.dto.catalog.CatalogRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

@Slf4j
@Service
public class ApiCatalogService {

    private final ObjectMapper mapper;
    private final Path file;
    private final ReentrantLock lock = new ReentrantLock();
    private ApiCatalogFile catalog = new ApiCatalogFile();

    public ApiCatalogService(
            ObjectMapper objectMapper,
            @Value("${api.catalog.file:./src/main/resources/api-collections/catalog.json}") String filePath
    ) {
        this.mapper = objectMapper.copy().enable(SerializationFeature.INDENT_OUTPUT);
        this.file = Path.of(filePath);
    }

    @PostConstruct
    public void init() {
        lock.lock();
        try {
            catalog = loadUnlocked();
        } finally {
            lock.unlock();
        }
    }

    public ApiCatalogFile getCatalog() {
        lock.lock();
        try {
            return catalog;
        } finally {
            lock.unlock();
        }
    }

    public ApiCatalogFile replaceCatalog(ApiCatalogFile incoming) {
        if (incoming == null) {
            throw new IllegalArgumentException("Catalog body is required");
        }
        return persist(incoming);
    }

    public CatalogCollection upsertCollection(CatalogCollection incoming) {
        if (incoming == null) {
            throw new IllegalArgumentException("Collection is required");
        }
        lock.lock();
        try {
            if (!StringUtils.hasText(incoming.getId())) {
                incoming.setId(slug(incoming.getName()));
            }
            List<CatalogCollection> collections = catalog.getCollections();
            int index = indexOfCollection(incoming.getId());
            if (index < 0) {
                collections.add(incoming);
            } else {
                CatalogCollection existing = collections.get(index);
                mergeCollection(existing, incoming);
                incoming = existing;
            }
            saveUnlocked();
            return incoming;
        } finally {
            lock.unlock();
        }
    }

    public void deleteCollection(String collectionId) {
        lock.lock();
        try {
            boolean removed = catalog.getCollections().removeIf(col -> collectionId.equals(col.getId()));
            if (!removed) {
                throw new IllegalArgumentException("Collection not found: " + collectionId);
            }
            saveUnlocked();
        } finally {
            lock.unlock();
        }
    }

    public CatalogRequest upsertRequest(String collectionId, CatalogRequest incoming) {
        if (incoming == null) {
            throw new IllegalArgumentException("Request is required");
        }
        lock.lock();
        try {
            CatalogCollection collection = requireCollection(collectionId);
            if (!StringUtils.hasText(incoming.getId())) {
                incoming.setId(slug(collectionId + "-" + incoming.getName() + "-" + incoming.getMethod()));
            }
            int index = indexOfRequest(collection, incoming.getId());
            if (index < 0) {
                collection.getRequests().add(incoming);
            } else {
                CatalogRequest existing = collection.getRequests().get(index);
                mergeRequest(existing, incoming);
                incoming = existing;
            }
            saveUnlocked();
            return incoming;
        } finally {
            lock.unlock();
        }
    }

    public void deleteRequest(String collectionId, String requestId) {
        lock.lock();
        try {
            CatalogCollection collection = requireCollection(collectionId);
            boolean removed = collection.getRequests().removeIf(req -> requestId.equals(req.getId()));
            if (!removed) {
                throw new IllegalArgumentException("Request not found: " + requestId);
            }
            saveUnlocked();
        } finally {
            lock.unlock();
        }
    }

    public CatalogEnvironment upsertEnvironment(CatalogEnvironment incoming) {
        lock.lock();
        try {
            CatalogEnvironment saved = upsertEnvironmentUnlocked(incoming);
            saveUnlocked();
            return saved;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Merges environments and collections into the on-disk catalog without replacing Hub/OCC.
     * Existing collections keep their requests; imported requests are appended or updated by id.
     */
    public ApiCatalogFile importCatalog(ApiCatalogFile incoming) {
        if (incoming == null) {
            throw new IllegalArgumentException("Import body is required");
        }
        lock.lock();
        try {
            if (incoming.getEnvironments() != null) {
                for (CatalogEnvironment environment : incoming.getEnvironments()) {
                    upsertEnvironmentUnlocked(environment);
                }
            }
            if (incoming.getCollections() != null) {
                for (CatalogCollection collection : incoming.getCollections()) {
                    importCollectionUnlocked(collection);
                }
            }
            saveUnlocked();
            return catalog;
        } finally {
            lock.unlock();
        }
    }

    private CatalogEnvironment upsertEnvironmentUnlocked(CatalogEnvironment incoming) {
        if (incoming == null) {
            throw new IllegalArgumentException("Environment is required");
        }
        if (!StringUtils.hasText(incoming.getId()) && !StringUtils.hasText(incoming.getName())) {
            throw new IllegalArgumentException("Environment name is required");
        }
        if (!StringUtils.hasText(incoming.getId())) {
            incoming.setId(slug(incoming.getName()));
        }
        if (!StringUtils.hasText(incoming.getName())) {
            incoming.setName(incoming.getId());
        }
        if (incoming.getVariables() == null) {
            incoming.setVariables(new LinkedHashMap<>());
        }
        int index = -1;
        for (int i = 0; i < catalog.getEnvironments().size(); i++) {
            if (incoming.getId().equals(catalog.getEnvironments().get(i).getId())) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            catalog.getEnvironments().add(incoming);
            return incoming;
        }
        CatalogEnvironment existing = catalog.getEnvironments().get(index);
        existing.setName(incoming.getName());
        existing.setVariables(new LinkedHashMap<>(incoming.getVariables()));
        return existing;
    }

    private void importCollectionUnlocked(CatalogCollection incoming) {
        if (incoming == null || (!StringUtils.hasText(incoming.getName()) && !StringUtils.hasText(incoming.getId()))) {
            throw new IllegalArgumentException("Collection name is required");
        }
        if (!StringUtils.hasText(incoming.getId())) {
            incoming.setId(slug(incoming.getName()));
        }
        int index = indexOfCollection(incoming.getId());
        if (index < 0) {
            if (incoming.getRequests() == null) {
                incoming.setRequests(new ArrayList<>());
            }
            for (CatalogRequest request : incoming.getRequests()) {
                prepareImportedRequest(incoming.getId(), request);
            }
            catalog.getCollections().add(incoming);
            return;
        }
        CatalogCollection existing = catalog.getCollections().get(index);
        if (StringUtils.hasText(incoming.getName())) {
            existing.setName(incoming.getName());
        }
        if (incoming.getDescription() != null) {
            existing.setDescription(incoming.getDescription());
        }
        if (incoming.getBaseUrl() != null) {
            existing.setBaseUrl(incoming.getBaseUrl());
        }
        if (StringUtils.hasText(incoming.getKind())) {
            existing.setKind(incoming.getKind());
        }
        if (incoming.getEnvironmentId() != null) {
            existing.setEnvironmentId(incoming.getEnvironmentId());
        }
        if (incoming.getRequests() == null) {
            return;
        }
        for (CatalogRequest request : incoming.getRequests()) {
            prepareImportedRequest(existing.getId(), request);
            int requestIndex = indexOfRequest(existing, request.getId());
            if (requestIndex < 0) {
                existing.getRequests().add(request);
            } else {
                mergeRequest(existing.getRequests().get(requestIndex), request);
            }
        }
    }

    private void prepareImportedRequest(String collectionId, CatalogRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request is required");
        }
        if (!StringUtils.hasText(request.getMethod())) {
            request.setMethod("GET");
        } else {
            request.setMethod(request.getMethod().toUpperCase(Locale.ROOT));
        }
        if (!StringUtils.hasText(request.getId())) {
            request.setId(slug(collectionId + "-" + request.getName() + "-" + request.getMethod()));
        }
        if (request.getHeaders() == null) {
            request.setHeaders(new LinkedHashMap<>());
        }
    }

    private CatalogCollection requireCollection(String collectionId) {
        return catalog.getCollections().stream()
                .filter(col -> collectionId.equals(col.getId()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Collection not found: " + collectionId));
    }

    private int indexOfCollection(String id) {
        for (int i = 0; i < catalog.getCollections().size(); i++) {
            if (id.equals(catalog.getCollections().get(i).getId())) {
                return i;
            }
        }
        return -1;
    }

    private int indexOfRequest(CatalogCollection collection, String id) {
        List<CatalogRequest> requests = collection.getRequests();
        for (int i = 0; i < requests.size(); i++) {
            if (id.equals(requests.get(i).getId())) {
                return i;
            }
        }
        return -1;
    }

    private void mergeCollection(CatalogCollection existing, CatalogCollection incoming) {
        if (StringUtils.hasText(incoming.getName())) {
            existing.setName(incoming.getName());
        }
        if (incoming.getDescription() != null) {
            existing.setDescription(incoming.getDescription());
        }
        if (incoming.getBaseUrl() != null) {
            existing.setBaseUrl(incoming.getBaseUrl());
        }
        if (StringUtils.hasText(incoming.getKind())) {
            existing.setKind(incoming.getKind());
        }
        if (incoming.getEnvironmentId() != null) {
            existing.setEnvironmentId(incoming.getEnvironmentId());
        }
        if (incoming.getRequests() != null && !incoming.getRequests().isEmpty() && incoming.getRequests() != existing.getRequests()) {
            existing.setRequests(incoming.getRequests());
        }
    }

    private void mergeRequest(CatalogRequest existing, CatalogRequest incoming) {
        if (StringUtils.hasText(incoming.getName())) {
            existing.setName(incoming.getName());
        }
        if (incoming.getFolder() != null) {
            existing.setFolder(incoming.getFolder());
        }
        if (StringUtils.hasText(incoming.getMethod())) {
            existing.setMethod(incoming.getMethod().toUpperCase(Locale.ROOT));
        }
        if (incoming.getPath() != null) {
            existing.setPath(incoming.getPath());
        }
        if (incoming.getUrl() != null) {
            existing.setUrl(incoming.getUrl());
        }
        if (incoming.getHeaders() != null && !incoming.getHeaders().isEmpty()) {
            existing.setHeaders(incoming.getHeaders());
        }
        if (incoming.getBody() != null) {
            existing.setBody(incoming.getBody());
        }
        if (incoming.getDescription() != null) {
            existing.setDescription(incoming.getDescription());
        }
        if (incoming.getExpectedStatus() != null) {
            existing.setExpectedStatus(incoming.getExpectedStatus());
        }
    }

    private ApiCatalogFile persist(ApiCatalogFile incoming) {
        lock.lock();
        try {
            catalog = incoming;
            saveUnlocked();
            return catalog;
        } finally {
            lock.unlock();
        }
    }

    private ApiCatalogFile loadUnlocked() {
        try {
            if (Files.exists(file)) {
                log.info("Loading API catalog from {}", file.toAbsolutePath());
                return mapper.readValue(file.toFile(), ApiCatalogFile.class);
            }
            ClassPathResource resource = new ClassPathResource("api-collections/catalog.json");
            if (resource.exists()) {
                try (InputStream input = resource.getInputStream()) {
                    ApiCatalogFile loaded = mapper.readValue(input, ApiCatalogFile.class);
                    Files.createDirectories(file.getParent());
                    mapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), loaded);
                    log.info("Copied classpath API catalog to {}", file.toAbsolutePath());
                    return loaded;
                }
            }
            log.warn("No API catalog found at {} or on classpath; starting empty", file.toAbsolutePath());
            return new ApiCatalogFile();
        } catch (IOException exception) {
            throw new IllegalStateException("Could not load API catalog: " + exception.getMessage(), exception);
        }
    }

    private void saveUnlocked() {
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            mapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), catalog);
            log.info("Wrote API catalog {} collections to {}", catalog.getCollections().size(), file.toAbsolutePath());
        } catch (IOException exception) {
            throw new IllegalStateException("Could not write API catalog: " + exception.getMessage(), exception);
        }
    }

    static String slug(String raw) {
        String value = raw == null ? "" : raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (!StringUtils.hasText(value)) {
            return "item-" + UUID.randomUUID().toString().substring(0, 8);
        }
        if (value.length() > 72) {
            value = value.substring(0, 72);
        }
        return value;
    }
}
