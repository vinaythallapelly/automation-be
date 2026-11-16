package com.automationhub.service;

import com.automationhub.dto.HacFilePayload;
import com.automationhub.dto.HacFileRequest;
import com.automationhub.dto.HacFileResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class HacFileService {

    private final HacGroovyRunner hacGroovyRunner;
    private final HacFileOutputParser parser;
    private final OrderFileHistoryStore historyStore;

    public HacFileResponse preview(HacFileRequest request) {
        HacFileRequest safe = request == null ? new HacFileRequest() : request;
        validate(safe);
        String script = combinedScript(safe);
        return HacFileResponse.builder()
                .ok(true)
                .env(env(safe))
                .hacUrl(hacGroovyRunner.resolveHacUrl(env(safe), safe.getHacUrl()))
                .generate(generating(safe))
                .commit(safe.isCommit())
                .script(script)
                .files(List.of())
                .build();
    }

    public HacFileResponse run(HacFileRequest request) {
        HacFileRequest safe = request == null ? new HacFileRequest() : request;
        validate(safe);
        boolean generate = generating(safe);
        if (generate && !safe.isCommit()) {
            throw new IllegalArgumentException("Generate writes S3 files. Turn on HAC commit mode.");
        }
        String script = combinedScript(safe);
        String hacUrl = hacGroovyRunner.resolveHacUrl(env(safe), safe.getHacUrl());
        int timeout = generate ? Math.max(safe.getGenerateWaitSeconds() + 90, 180) : 120;
        timeout = Math.min(timeout, 420);
        log.info("HAC files run env={} order={} xml={} txt={} cdi={} master={} merchant={} generate={} commit={}",
                env(safe), safe.getOrderCode(), safe.isIncludeXml(), safe.isIncludeTxt(), safe.isIncludeCdi(),
                safe.isIncludeMasterSales(), safe.isIncludeMerchantSales(), generate, safe.isCommit());
        try {
            StringBuilder output = new StringBuilder();
            if (wantsLms(safe)) {
                output.append(hacGroovyRunner.execute(HacGroovyRunner.Run.builder()
                        .env(env(safe))
                        .hacUrl(safe.getHacUrl())
                        .username(safe.getHacUsername())
                        .password(safe.getHacPassword())
                        .script(renderLms(safe))
                        .commit(safe.isCommit())
                        .headless(safe.isHeadless())
                        .timeoutSeconds(timeout)
                        .build()));
            }
            if (wantsCdi(safe)) {
                if (!output.isEmpty()) {
                    output.append("\n\n========== LMS DONE, STARTING CDI ==========\n\n");
                }
                output.append(hacGroovyRunner.execute(HacGroovyRunner.Run.builder()
                        .env(env(safe))
                        .hacUrl(safe.getHacUrl())
                        .username(safe.getHacUsername())
                        .password(safe.getHacPassword())
                        .script(renderCdi(safe))
                        .commit(safe.isCommit())
                        .headless(safe.isHeadless())
                        .timeoutSeconds(timeout)
                        .build()));
            }
            if (safe.isIncludeMasterSales() || safe.isIncludeMerchantSales()) {
                if (!output.isEmpty()) {
                    output.append("\n\n========== LMS/CDI DONE, STARTING MASTER/MERCHANT SALES ==========\n\n");
                }
                output.append(hacGroovyRunner.execute(HacGroovyRunner.Run.builder()
                        .env(env(safe))
                        .hacUrl(safe.getHacUrl())
                        .username(safe.getHacUsername())
                        .password(safe.getHacPassword())
                        .script(renderMasterSales(safe))
                        .commit(safe.isCommit())
                        .headless(safe.isHeadless())
                        .timeoutSeconds(timeout)
                        .build()));
            }
            List<HacFilePayload> files = parser.parse(output.toString());
            if (historyStore != null) {
                historyStore.append(safe.getOrderCode(), env(safe), generate, files);
            }
            return HacFileResponse.builder()
                    .ok(true)
                    .env(env(safe))
                    .hacUrl(hacUrl)
                    .generate(generate)
                    .commit(safe.isCommit())
                    .script(script)
                    .output(output.toString())
                    .files(files)
                    .build();
        } catch (Exception ex) {
            log.error("HAC files run failed: {}", ex.getMessage(), ex);
            return HacFileResponse.builder()
                    .ok(false)
                    .env(env(safe))
                    .hacUrl(hacUrl)
                    .generate(generate)
                    .commit(safe.isCommit())
                    .script(script)
                    .error(ex.getMessage())
                    .files(List.of())
                    .build();
        }
    }

    private void validate(HacFileRequest request) {
        if (!wantsLms(request) && !wantsCdi(request)
                && !request.isIncludeMasterSales() && !request.isIncludeMerchantSales()) {
            throw new IllegalArgumentException("Select XML, TXT, CDI, Master sales, or Merchant sales.");
        }
        boolean xml = request.isIncludeXml() || request.isIncludeReturnXml();
        boolean hasOrder = StringUtils.hasText(request.getOrderCode());
        if (xml && !hasOrder) {
            throw new IllegalArgumentException("ORDER_CODE is required for XML / Refund XML.");
        }
        if (hasOrder) {
            return;
        }
        if ((request.isIncludeTxt() || request.isIncludeReturnTxt())
                && (!StringUtils.hasText(request.getTxtFromDate()) || !StringUtils.hasText(request.getTxtToDate()))) {
            throw new IllegalArgumentException("Set TXT From/To dates, or enter an ORDER_CODE.");
        }
        if (wantsCdi(request)
                && (!StringUtils.hasText(request.getCdiFromDate()) || !StringUtils.hasText(request.getCdiToDate()))) {
            throw new IllegalArgumentException("Set CDI From/To dates, or enter an ORDER_CODE.");
        }
        if ((request.isIncludeMasterSales() || request.isIncludeMerchantSales())
                && (!StringUtils.hasText(request.getMasterFromDate()) || !StringUtils.hasText(request.getMasterToDate()))) {
            throw new IllegalArgumentException("Set Master/Merchant From/To dates, or enter an ORDER_CODE.");
        }
    }

    private boolean wantsLms(HacFileRequest request) {
        return request.isIncludeXml() || request.isIncludeReturnXml()
                || request.isIncludeTxt() || request.isIncludeReturnTxt();
    }

    private boolean wantsCdi(HacFileRequest request) {
        return request.isIncludeCdi() || request.isIncludeReturnCdi()
                || request.isIncludeShopTogether() || request.isIncludeShopTogetherRefund()
                || request.isIncludeCustomerFile();
    }

    private boolean generating(HacFileRequest request) {
        return request.isGenerateIfMissing() || request.isForceGenerate();
    }

    private String combinedScript(HacFileRequest request) {
        List<String> parts = new ArrayList<>();
        if (wantsLms(request)) {
            parts.add(renderLms(request));
        }
        if (wantsCdi(request)) {
            parts.add(renderCdi(request));
        }
        if (request.isIncludeMasterSales() || request.isIncludeMerchantSales()) {
            parts.add(renderMasterSales(request));
        }
        if (parts.size() == 1) {
            return parts.get(0);
        }
        return String.join("\n\nprintln \"\"\nprintln \"========== NEXT SCRIPT ==========\"\nprintln \"\"\n\n", parts);
    }

    private String renderLms(HacFileRequest request) {
        return load("hac/lms-files.groovy")
                .replace("__ORDER_CODE__", groovyString(request.getOrderCode()))
                .replace("__GENERATE_IF_MISSING__", String.valueOf(request.isGenerateIfMissing()))
                .replace("__FORCE_GENERATE__", String.valueOf(request.isForceGenerate()))
                .replace("__INCLUDE_XML__", String.valueOf(request.isIncludeXml()))
                .replace("__INCLUDE_TXT__", String.valueOf(request.isIncludeTxt()))
                .replace("__INCLUDE_RETURN_XML__", String.valueOf(request.isIncludeReturnXml()))
                .replace("__INCLUDE_RETURN_TXT__", String.valueOf(request.isIncludeReturnTxt()))
                .replace("__PRINT_CONTENT__", String.valueOf(request.isPrintContent()))
                .replace("__MAX_PRINT_CHARS__", String.valueOf(clamp(request.getMaxPrintChars(), 20_000, 250_000)))
                .replace("__TXT_S3_SEARCH_DAYS__", String.valueOf(clamp(request.getTxtSearchDays(), 1, 60)))
                .replace("__TXT_FROM_DATE__", groovyString(request.getTxtFromDate()))
                .replace("__TXT_TO_DATE__", groovyString(request.getTxtToDate()));
    }

    private String renderCdi(HacFileRequest request) {
        return load("hac/cdi-files.groovy")
                .replace("__ORDER_CODE__", groovyString(request.getOrderCode()))
                .replace("__GENERATE_IF_MISSING__", String.valueOf(request.isGenerateIfMissing()))
                .replace("__INCLUDE_CDI__", String.valueOf(request.isIncludeCdi()))
                .replace("__INCLUDE_REFUND_CDI__", String.valueOf(request.isIncludeReturnCdi()))
                .replace("__INCLUDE_SHOP_TOGETHER__", String.valueOf(request.isIncludeShopTogether()))
                .replace("__INCLUDE_SHOP_TOGETHER_REFUND__", String.valueOf(request.isIncludeShopTogetherRefund()))
                .replace("__INCLUDE_CUSTOMER_FILE__", String.valueOf(request.isIncludeCustomerFile()))
                .replace("__PRINT_CONTENT__", String.valueOf(request.isPrintContent()))
                .replace("__MAX_PRINT_CHARS__", String.valueOf(clamp(request.getMaxPrintChars(), 20_000, 250_000)))
                .replace("__SEARCH_DAYS_AFTER__", String.valueOf(clamp(request.getSearchDaysAfter(), 1, 30)))
                .replace("__GENERATE_WAIT_SECONDS__", String.valueOf(clamp(request.getGenerateWaitSeconds(), 30, 400)))
                .replace("__CDI_FROM_DATE__", groovyString(request.getCdiFromDate()))
                .replace("__CDI_TO_DATE__", groovyString(request.getCdiToDate()));
    }

    private String renderMasterSales(HacFileRequest request) {
        return load("hac/master-sales-files.groovy")
                .replace("__ORDER_CODE__", groovyString(request.getOrderCode()))
                .replace("__INCLUDE_MASTER_SALES__", String.valueOf(request.isIncludeMasterSales()))
                .replace("__INCLUDE_MERCHANT_SALES__", String.valueOf(request.isIncludeMerchantSales()))
                .replace("__MAX_PRINT_CHARS__", String.valueOf(clamp(request.getMaxPrintChars(), 20_000, 250_000)))
                .replace("__MASTER_FROM_DATE__", groovyString(request.getMasterFromDate()))
                .replace("__MASTER_TO_DATE__", groovyString(request.getMasterToDate()));
    }

    private String load(String path) {
        try (var in = new ClassPathResource(path).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new RuntimeException("Could not load " + path, ex);
        }
    }

    private String env(HacFileRequest request) {
        if (!StringUtils.hasText(request.getEnv())) {
            return "local";
        }
        return request.getEnv().trim().toLowerCase(Locale.ROOT);
    }

    private String groovyString(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private int clamp(int value, int min, int max) {
        if (value < min) {
            return min;
        }
        return Math.min(value, max);
    }
}
