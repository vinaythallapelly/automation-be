package com.automationhub.service;

import com.automationhub.dto.HttpProxyRequest;
import com.automationhub.dto.HttpProxyResponse;
import com.automationhub.dto.trex.TrexApiOperation;
import com.automationhub.dto.trex.TrexGraphqlRequest;
import com.automationhub.dto.trex.TrexGraphqlResponse;
import com.automationhub.dto.trex.TrexKeyRequest;
import com.automationhub.dto.trex.TrexKeyResponse;
import com.automationhub.dto.trex.TrexSavedApisFile;
import com.automationhub.dto.trex.TrexTargetResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

@Slf4j
@Service
public class TrexUtilitiesService {

    public static final String TARGET_DEV = "dev";
    public static final String TARGET_UAT = "uat";
    public static final String INITIATE_REFUND_ID = "InitiateRefundAPI";
    private static final String LEGACY_REFUND_ID = "initiate-refund";
    private static final String HYBRIS_CATALOG = "trex/hybris-integration-apis.json";
    public static final String INITIATE_REFUND_QUERY =
            "{\"query\": \"mutation MyMutation { ecsIntegrationsCreateRefund(body: %s) { code data { refunds { id amount quantity shippingAmount orderLineId reasonCode currencyIsoCode } } message }}\"}";
    public static final String INITIATE_REFUND_BODY = """
            {
              "refunds": [
                {
                  "orderLineId": "",
                  "amount": 0,
                  "quantity": 1,
                  "shippingAmount": 0,
                  "reasonCode": "34",
                  "currencyIsoCode": "SGD"
                }
              ]
            }""";

    private static final String KEY_BEGIN = "###BEGIN_TREX_KEY###";
    private static final String KEY_END = "###END_TREX_KEY###";

    private final ObjectMapper mapper;
    private final HacGroovyRunner hacGroovyRunner;
    private final HttpProxyService httpProxyService;
    private final Path file;
    private final String graphqlDev;
    private final String graphqlUat;
    private final ReentrantLock lock = new ReentrantLock();
    private TrexSavedApisFile catalog = new TrexSavedApisFile();

    public TrexUtilitiesService(
            ObjectMapper objectMapper,
            HacGroovyRunner hacGroovyRunner,
            HttpProxyService httpProxyService,
            @Value("${trex.saved-apis.file:./src/main/resources/trex/saved-apis.json}") String filePath,
            @Value("${trex.graphql.dev:https://apis-dev.ishopchangi.com/graphql}") String graphqlDev,
            @Value("${trex.graphql.uat:https://apis-uat.ishopchangi.com/graphql}") String graphqlUat
    ) {
        this.mapper = objectMapper;
        this.hacGroovyRunner = hacGroovyRunner;
        this.httpProxyService = httpProxyService;
        this.file = Path.of(filePath);
        this.graphqlDev = graphqlDev;
        this.graphqlUat = graphqlUat;
    }

    @PostConstruct
    public void init() {
        lock.lock();
        try {
            catalog = loadUnlocked();
            ensureBuiltInUnlocked();
        } finally {
            lock.unlock();
        }
    }

    public List<TrexTargetResponse> targets(String hubEnv) {
        String hacDev = hacEnvForTarget(TARGET_DEV, hubEnv);
        String hacUat = hacEnvForTarget(TARGET_UAT, hubEnv);
        return List.of(
                TrexTargetResponse.builder()
                        .id(TARGET_DEV)
                        .name("TREX Dev")
                        .graphqlUrl(graphqlDev)
                        .hacEnv(hacDev)
                        .build(),
                TrexTargetResponse.builder()
                        .id(TARGET_UAT)
                        .name("TREX UAT")
                        .graphqlUrl(graphqlUat)
                        .hacEnv(hacUat)
                        .build()
        );
    }

    public String defaultTarget(String hubEnv) {
        String hub = normalizeHub(hubEnv);
        if (TARGET_UAT.equals(hub) || "uat2".equals(hub)) {
            return TARGET_UAT;
        }
        return TARGET_DEV;
    }

    public TrexKeyResponse loadApiKey(TrexKeyRequest request) {
        TrexKeyRequest safe = request == null ? new TrexKeyRequest() : request;
        String target = normalizeTarget(safe.getTrexTarget(), safe.getEnv());
        String hacEnv = hacEnvForTarget(target, safe.getEnv());
        String hacUrl = hacGroovyRunner.resolveHacUrl(hacEnv, safe.getHacUrl());
        String script;
        try {
            script = loadKeyScript();
        } catch (RuntimeException exception) {
            return TrexKeyResponse.builder()
                    .ok(false)
                    .trexTarget(target)
                    .graphqlUrl(graphqlUrl(target))
                    .hacEnv(hacEnv)
                    .hacUrl(hacUrl)
                    .error(exception.getMessage())
                    .build();
        }
        try {
            String output = hacGroovyRunner.execute(HacGroovyRunner.Run.builder()
                    .env(hacEnv)
                    .hacUrl(safe.getHacUrl())
                    .username(safe.getHacUsername())
                    .password(safe.getHacPassword())
                    .script(script)
                    .commit(false)
                    .headless(safe.isHeadless())
                    .timeoutSeconds(120)
                    .build());
            String apiKey = parseApiKey(output);
            if (!StringUtils.hasText(apiKey)) {
                return TrexKeyResponse.builder()
                        .ok(false)
                        .trexTarget(target)
                        .graphqlUrl(graphqlUrl(target))
                        .hacEnv(hacEnv)
                        .hacUrl(hacUrl)
                        .output(output)
                        .error("HAC returned an empty AppSync key. secretsManagerService.getAppSyncApiKey() was null.")
                        .build();
            }
            log.info("Loaded TREX AppSync key for target={} hacEnv={} length={}", target, hacEnv, apiKey.length());
            return TrexKeyResponse.builder()
                    .ok(true)
                    .trexTarget(target)
                    .graphqlUrl(graphqlUrl(target))
                    .hacEnv(hacEnv)
                    .hacUrl(hacUrl)
                    .apiKey(apiKey)
                    .output(maskOutput(output, apiKey))
                    .build();
        } catch (Exception exception) {
            log.error("TREX AppSync key load failed: {}", exception.getMessage(), exception);
            return TrexKeyResponse.builder()
                    .ok(false)
                    .trexTarget(target)
                    .graphqlUrl(graphqlUrl(target))
                    .hacEnv(hacEnv)
                    .hacUrl(hacUrl)
                    .error(exception.getMessage())
                    .build();
        }
    }

    public TrexGraphqlResponse execute(TrexGraphqlRequest request) {
        TrexGraphqlRequest safe = request == null ? new TrexGraphqlRequest() : request;
        String target = normalizeTarget(safe.getTrexTarget(), safe.getEnv());
        if (!StringUtils.hasText(safe.getApiKey())) {
            TrexKeyRequest keyRequest = new TrexKeyRequest();
            keyRequest.setTrexTarget(target);
            keyRequest.setEnv(safe.getEnv());
            keyRequest.setHacUrl(safe.getHacUrl());
            keyRequest.setHeadless(safe.isHeadless());
            TrexKeyResponse loaded = loadApiKey(keyRequest);
            if (!loaded.isOk() || !StringUtils.hasText(loaded.getApiKey())) {
                throw new IllegalArgumentException(StringUtils.hasText(loaded.getError())
                        ? loaded.getError()
                        : "x-api-key is required. Load it from HAC first.");
            }
            safe.setApiKey(loaded.getApiKey());
        }
        String url = graphqlUrl(target);
        String parameterJson = parameterJson(safe);
        String httpBody = prettyJson(buildHttpBody(safe.getQuery(), parameterJson));
        String apiKey = safe.getApiKey().trim();
        Map<String, String> headers = new java.util.LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("Accept", "application/json");
        headers.put("x-api-key", apiKey);
        HttpProxyRequest proxy = new HttpProxyRequest();
        proxy.setUrl(url);
        proxy.setMethod("POST");
        proxy.setHeaders(headers);
        proxy.setBody(httpBody);
        HttpProxyResponse response = httpProxyService.execute(proxy);
        boolean ok = response.getError() == null && response.getStatus() >= 200 && response.getStatus() < 300;
        return TrexGraphqlResponse.builder()
                .ok(ok && !graphqlFailed(response.getBody()))
                .trexTarget(target)
                .method("POST")
                .url(url)
                .status(response.getStatus())
                .requestHeaders(headers)
                .requestBody(httpBody)
                .curl(TrexCurl.post(url, apiKey, httpBody))
                .responseBody(prettyJson(response.getBody()))
                .error(response.getError())
                .build();
    }

    public List<TrexApiOperation> listApis() {
        lock.lock();
        try {
            return copyOperations(catalog.getOperations());
        } finally {
            lock.unlock();
        }
    }

    public TrexApiOperation upsertApi(TrexApiOperation incoming) {
        if (incoming == null) {
            throw new IllegalArgumentException("API body is required.");
        }
        lock.lock();
        try {
            if (!StringUtils.hasText(incoming.getId())) {
                incoming.setId(slug(incoming.getName()));
            }
            incoming.setId(incoming.getId().trim());
            if (!StringUtils.hasText(incoming.getName())) {
                incoming.setName(incoming.getId());
            }
            if (!StringUtils.hasText(incoming.getQuery())) {
                throw new IllegalArgumentException("query is required.");
            }
            int index = indexOf(incoming.getId());
            boolean builtIn = INITIATE_REFUND_ID.equals(incoming.getId())
                    || (index >= 0 && catalog.getOperations().get(index).isBuiltIn());
            incoming.setBuiltIn(builtIn);
            if (index < 0) {
                catalog.getOperations().add(copy(incoming));
            } else {
                TrexApiOperation existing = catalog.getOperations().get(index);
                existing.setName(incoming.getName().trim());
                existing.setQuery(incoming.getQuery());
                existing.setBody(incoming.getBody());
                existing.setDescription(incoming.getDescription());
                existing.setBuiltIn(builtIn);
                incoming = existing;
            }
            saveUnlocked();
            return copy(incoming);
        } finally {
            lock.unlock();
        }
    }

    public List<TrexApiOperation> uploadApis(List<TrexApiOperation> incoming) {
        if (incoming == null || incoming.isEmpty()) {
            throw new IllegalArgumentException("Upload at least one TREX API.");
        }
        List<TrexApiOperation> saved = new ArrayList<>();
        for (TrexApiOperation operation : incoming) {
            saved.add(upsertApi(operation));
        }
        return saved;
    }

    public void deleteApi(String id) {
        if (!StringUtils.hasText(id)) {
            throw new IllegalArgumentException("API id is required.");
        }
        lock.lock();
        try {
            TrexApiOperation existing = indexOf(id.trim()) >= 0 ? catalog.getOperations().get(indexOf(id.trim())) : null;
            if (existing != null && existing.isBuiltIn()) {
                throw new IllegalArgumentException("Cannot delete a built-in TREX API.");
            }
            boolean removed = catalog.getOperations().removeIf(op -> id.equals(op.getId()) && !op.isBuiltIn());
            if (!removed) {
                throw new IllegalArgumentException("API not found: " + id);
            }
            saveUnlocked();
        } finally {
            lock.unlock();
        }
    }

    public String graphqlUrl(String target) {
        return TARGET_UAT.equals(normalizeTarget(target, null)) ? graphqlUat : graphqlDev;
    }

    String hacEnvForTarget(String trexTarget, String hubEnv) {
        if (TARGET_UAT.equals(normalizeTarget(trexTarget, hubEnv))) {
            return TARGET_UAT;
        }
        String hub = normalizeHub(hubEnv);
        if (TARGET_UAT.equals(hub) || "uat2".equals(hub)) {
            return "local";
        }
        if ("sit".equals(hub) || TARGET_DEV.equals(hub) || "localhost".equals(hub) || "local".equals(hub)) {
            return "local".equals(hub) || "localhost".equals(hub) ? "local" : hub;
        }
        return "local";
    }

    String buildHttpBody(String query, String body) {
        return TrexQueryBinder.bind(mapper, query, body);
    }

    String parameterJson(TrexGraphqlRequest request) {
        if (request.getParameters() != null && !request.getParameters().isEmpty()) {
            try {
                return mapper.writeValueAsString(request.getParameters());
            } catch (Exception exception) {
                throw new IllegalArgumentException("parameters must be JSON-serializable: " + exception.getMessage());
            }
        }
        return request.getBody();
    }

    private String prettyJson(String raw) {
        if (!StringUtils.hasText(raw)) {
            return raw;
        }
        try {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(mapper.readTree(raw));
        } catch (Exception ignored) {
            return raw;
        }
    }

    private boolean graphqlFailed(String responseBody) {
        if (!StringUtils.hasText(responseBody)) {
            return false;
        }
        try {
            JsonNode root = mapper.readTree(responseBody);
            return root.has("errors") && root.get("errors").isArray() && !root.get("errors").isEmpty();
        } catch (Exception ignored) {
            return false;
        }
    }

    private String parseApiKey(String output) {
        if (!StringUtils.hasText(output)) {
            return "";
        }
        int start = output.indexOf(KEY_BEGIN);
        int end = output.indexOf(KEY_END);
        if (start >= 0 && end > start) {
            String raw = output.substring(start + KEY_BEGIN.length(), end).trim();
            return stripKey(raw);
        }
        return "";
    }

    private String stripKey(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.startsWith("\"") && value.endsWith("\"") && value.length() >= 2) {
            value = value.substring(1, value.length() - 1);
        }
        if ("null".equalsIgnoreCase(value)) {
            return "";
        }
        return value.replace("&quot;", "\"").trim();
    }

    private String maskOutput(String output, String apiKey) {
        if (!StringUtils.hasText(output) || !StringUtils.hasText(apiKey)) {
            return output;
        }
        return output.replace(apiKey, "****");
    }

    private String loadKeyScript() {
        try (InputStream in = new ClassPathResource("hac/trex-appsync-key.groovy").getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception exception) {
            throw new RuntimeException("Could not load trex-appsync-key.groovy", exception);
        }
    }

    private String normalizeTarget(String trexTarget, String hubEnv) {
        String value = trexTarget == null ? "" : trexTarget.trim().toLowerCase(Locale.ROOT);
        if ("trex".equals(value) || "trex-uat".equals(value) || TARGET_UAT.equals(value)) {
            return TARGET_UAT;
        }
        if ("trex-dev".equals(value) || TARGET_DEV.equals(value)) {
            return TARGET_DEV;
        }
        if (!StringUtils.hasText(value)) {
            return defaultTarget(hubEnv);
        }
        throw new IllegalArgumentException("TREX target must be dev or uat (not local).");
    }

    private String normalizeHub(String hubEnv) {
        return hubEnv == null ? "local" : hubEnv.trim().toLowerCase(Locale.ROOT);
    }

    private TrexSavedApisFile loadUnlocked() {
        try {
            if (Files.exists(file)) {
                log.info("Loading TREX saved APIs from {}", file.toAbsolutePath());
                return mapper.readValue(file.toFile(), TrexSavedApisFile.class);
            }
            ClassPathResource resource = new ClassPathResource("trex/saved-apis.json");
            if (resource.exists()) {
                try (InputStream input = resource.getInputStream()) {
                    TrexSavedApisFile loaded = mapper.readValue(input, TrexSavedApisFile.class);
                    Files.createDirectories(file.getParent());
                    mapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), loaded);
                    log.info("Copied classpath TREX saved APIs to {}", file.toAbsolutePath());
                    return loaded;
                }
            }
            log.warn("No TREX saved APIs at {} or on classpath; starting with built-in refund", file.toAbsolutePath());
            TrexSavedApisFile empty = new TrexSavedApisFile();
            empty.getOperations().add(builtInRefund());
            return empty;
        } catch (IOException exception) {
            throw new IllegalStateException("Could not load TREX saved APIs: " + exception.getMessage(), exception);
        }
    }

    private void ensureBuiltInUnlocked() {
        int legacy = indexOf(LEGACY_REFUND_ID);
        if (legacy >= 0 && indexOf(INITIATE_REFUND_ID) < 0) {
            catalog.getOperations().get(legacy).setId(INITIATE_REFUND_ID);
        }
        for (TrexApiOperation builtin : loadHybrisCatalog()) {
            int index = indexOf(builtin.getId());
            if (index < 0) {
                catalog.getOperations().add(copy(builtin));
                continue;
            }
            TrexApiOperation existing = catalog.getOperations().get(index);
            existing.setBuiltIn(true);
            existing.setName(builtin.getName());
            existing.setQuery(builtin.getQuery());
            existing.setDescription(builtin.getDescription());
            if (!StringUtils.hasText(existing.getBody())) {
                existing.setBody(builtin.getBody());
            }
        }
        if (indexOf(INITIATE_REFUND_ID) < 0) {
            catalog.getOperations().add(0, builtInRefund());
        }
        saveUnlocked();
    }

    private List<TrexApiOperation> loadHybrisCatalog() {
        ClassPathResource resource = new ClassPathResource(HYBRIS_CATALOG);
        if (!resource.exists()) {
            return List.of(builtInRefund());
        }
        try (InputStream input = resource.getInputStream()) {
            TrexSavedApisFile loaded = mapper.readValue(input, TrexSavedApisFile.class);
            return loaded.getOperations() == null ? List.of(builtInRefund()) : loaded.getOperations();
        } catch (Exception exception) {
            log.warn("Could not load {}: {}", HYBRIS_CATALOG, exception.getMessage());
            return List.of(builtInRefund());
        }
    }

    private TrexApiOperation builtInRefund() {
        TrexApiOperation operation = new TrexApiOperation();
        operation.setId(INITIATE_REFUND_ID);
        operation.setName("Initiate refund");
        operation.setQuery(INITIATE_REFUND_QUERY);
        operation.setBody(INITIATE_REFUND_BODY);
        operation.setDescription("Hybris InitiateRefundAPI. Direct TREX GraphQL; HAC is only used for x-api-key.");
        operation.setBuiltIn(true);
        return operation;
    }

    private void saveUnlocked() {
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            mapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), catalog);
            log.info("Wrote {} TREX APIs to {}", catalog.getOperations().size(), file.toAbsolutePath());
        } catch (IOException exception) {
            throw new IllegalStateException("Could not write TREX saved APIs: " + exception.getMessage(), exception);
        }
    }

    private int indexOf(String id) {
        List<TrexApiOperation> operations = catalog.getOperations();
        for (int i = 0; i < operations.size(); i++) {
            if (id.equals(operations.get(i).getId())) {
                return i;
            }
        }
        return -1;
    }

    private static List<TrexApiOperation> copyOperations(List<TrexApiOperation> operations) {
        List<TrexApiOperation> copy = new ArrayList<>();
        if (operations == null) {
            return copy;
        }
        for (TrexApiOperation operation : operations) {
            copy.add(copy(operation));
        }
        return copy;
    }

    private static TrexApiOperation copy(TrexApiOperation operation) {
        if (operation == null) {
            return null;
        }
        return TrexApiOperation.builder()
                .id(operation.getId())
                .name(operation.getName())
                .query(operation.getQuery())
                .body(operation.getBody())
                .description(operation.getDescription())
                .builtIn(operation.isBuiltIn())
                .parameters(TrexQueryBinder.describe(operation.getQuery()))
                .build();
    }

    static String slug(String raw) {
        String value = raw == null ? "" : raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (!StringUtils.hasText(value)) {
            return "trex-" + UUID.randomUUID().toString().substring(0, 8);
        }
        if (value.length() > 72) {
            value = value.substring(0, 72);
        }
        return value;
    }
}
