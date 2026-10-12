package com.automationhub.bcrs;

import com.automationhub.entity.Action;
import com.automationhub.entity.SuiteAction;
import com.automationhub.entity.TestSuite;
import com.automationhub.enums.ExecutionType;
import com.automationhub.execution.JsonParams;
import com.automationhub.repository.ActionRepository;
import com.automationhub.repository.SuiteActionRepository;
import com.automationhub.repository.TestSuiteRepository;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;
import lombok.Setter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

@Component
@Order(200)
public class BcrsCatalogSeeder implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(BcrsCatalogSeeder.class);

    private final ObjectMapper objectMapper;
    private final ActionRepository actionRepository;
    private final TestSuiteRepository testSuiteRepository;
    private final SuiteActionRepository suiteActionRepository;
    private final JsonParams jsonParams;

    public BcrsCatalogSeeder(
            ObjectMapper objectMapper,
            ActionRepository actionRepository,
            TestSuiteRepository testSuiteRepository,
            SuiteActionRepository suiteActionRepository,
            JsonParams jsonParams) {
        this.objectMapper = objectMapper;
        this.actionRepository = actionRepository;
        this.testSuiteRepository = testSuiteRepository;
        this.suiteActionRepository = suiteActionRepository;
        this.jsonParams = jsonParams;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        for (int attempt = 1; attempt <= 6; attempt++) {
            try {
                seedCatalog();
                return;
            } catch (Exception exception) {
                if (attempt < 6 && isBusy(exception)) {
                    LOG.warn("SQLite busy during BCRS seed, retry {}/6", attempt);
                    sleep(250L * attempt);
                    continue;
                }
                LOG.warn("BCRS catalog seed skipped: {}", exception.getMessage());
                return;
            }
        }
    }

    public void seedCatalog() throws Exception {
        ClassPathResource resource = new ClassPathResource("bcrs/bcrs-suites.json");
        SeedFile seed;
        try (InputStream in = resource.getInputStream()) {
            seed = objectMapper.readValue(in, SeedFile.class);
        }
        if (seed.getActions() != null) {
            for (ActionDef def : seed.getActions()) {
                seedAction(def);
            }
        }
        if (seed.getSuites() != null) {
            int order = 1;
            for (SuiteDef def : seed.getSuites()) {
                seedSuite(def, order++);
            }
        }
        LOG.info("BCRS catalog seed complete. actions={} suites={}",
                actionRepository.count(), testSuiteRepository.count());
    }

    private void seedAction(ActionDef def) {
        Action existing = actionRepository.findByActionCode(def.getCode()).orElse(null);
        if (existing != null) {
            existing.setActionName(def.getName());
            existing.setExecutionType(parseType(def.getType()));
            actionRepository.save(existing);
            return;
        }
        Action action = Action.builder()
                .actionCode(def.getCode())
                .actionName(def.getName())
                .executionType(parseType(def.getType()))
                .build();
        Action saved = actionRepository.save(action);
        saved.setActionId(String.format("ACTION-%05d", saved.getId()));
        actionRepository.save(saved);
    }

    private void seedSuite(SuiteDef def, int sortOrder) {
        TestSuite saved = testSuiteRepository.findBySuiteCode(def.getCode()).orElse(null);
        if (saved == null) {
            TestSuite suite = TestSuite.builder()
                    .suiteCode(def.getCode())
                    .suiteName(def.getName())
                    .active(true)
                    .sortOrder(sortOrder)
                    .build();
            saved = testSuiteRepository.save(suite);
            saved.setSuiteId(String.format("TEST_SUITE-%05d", saved.getId()));
            saved = testSuiteRepository.save(saved);
        } else {
            saved.setSuiteName(def.getName());
            saved.setSortOrder(sortOrder);
            saved = testSuiteRepository.save(saved);
        }

        suiteActionRepository.flush();
        suiteActionRepository.deleteBySuiteId(saved.getSuiteId());
        suiteActionRepository.flush();

        int order = 1;
        if (def.getSteps() == null) {
            return;
        }
        for (StepDef step : def.getSteps()) {
            Action action = actionRepository.findByActionCode(step.getAction())
                    .orElseThrow(() -> new IllegalStateException("Unknown action in suite seed: " + step.getAction()));
            SuiteAction mapping = SuiteAction.builder()
                    .suiteId(saved.getSuiteId())
                    .actionId(action.getActionId())
                    .executionOrder(order++)
                    .parameters(jsonParams.stringify(step.getParams()))
                    .build();
            suiteActionRepository.save(mapping);
        }
    }

    private static boolean isBusy(Throwable throwable) {
        for (Throwable current = throwable; current != null; current = current.getCause()) {
            if (current instanceof CannotAcquireLockException) {
                return true;
            }
            String message = current.getMessage();
            if (message != null && (message.contains("SQLITE_BUSY") || message.contains("database is locked"))) {
                return true;
            }
        }
        return false;
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private ExecutionType parseType(String type) {
        if (type == null) {
            return ExecutionType.PLAYWRIGHT;
        }
        try {
            return ExecutionType.valueOf(type);
        } catch (IllegalArgumentException ex) {
            return ExecutionType.PLAYWRIGHT;
        }
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SeedFile {
        private List<ActionDef> actions;
        private List<SuiteDef> suites;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ActionDef {
        private String code;
        private String name;
        private String type;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SuiteDef {
        private String code;
        private String name;
        private List<StepDef> steps;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class StepDef {
        private String action;
        private Map<String, Object> params;
    }
}
