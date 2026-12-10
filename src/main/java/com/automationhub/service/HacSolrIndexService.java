package com.automationhub.service;

import com.automationhub.dto.HacSolrIndexRequest;
import com.automationhub.dto.HacSolrIndexResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class HacSolrIndexService {

    public static final List<String> DEFAULT_CRON_JOBS = List.of(
            "cag_promotions-full-cronjob",
            "full-cagIndex-cronJob"
    );

    private static final Pattern OK = Pattern.compile("OK=([A-Z_]+)");
    private static final Pattern CRON_LINE = Pattern.compile(
            "CRON=(\\S+)\\s+STATUS=(\\S+)\\s+RESULT=(\\S+)(?:\\s+WAIT_DONE=(\\S+))?");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HacGroovyRunner hacGroovyRunner;

    public HacSolrIndexResponse run(HacSolrIndexRequest request) {
        HacSolrIndexRequest safe = request == null ? new HacSolrIndexRequest() : request;
        String mode = StringUtils.hasText(safe.getMode()) ? safe.getMode().trim().toUpperCase(Locale.ROOT) : "RUN";
        safe.setMode(mode);
        String env = StringUtils.hasText(safe.getEnv()) ? safe.getEnv().trim() : "local";
        String hacUrl = hacGroovyRunner.resolveHacUrl(env, safe.getHacUrl());
        try {
            String script = render(safe);
            int timeout = safe.getTimeoutSeconds() == null ? 420 : Math.max(90, safe.getTimeoutSeconds());
            String output = hacGroovyRunner.execute(HacGroovyRunner.Run.builder()
                    .env(env)
                    .hacUrl(safe.getHacUrl())
                    .username(safe.getHacUsername())
                    .password(safe.getHacPassword())
                    .script(script)
                    .commit(true)
                    .headless(safe.isHeadless())
                    .timeoutSeconds(timeout)
                    .build());
            return parse(env, hacUrl, mode, output);
        } catch (Exception ex) {
            log.error("Solr index trigger failed mode={}: {}", mode, ex.getMessage(), ex);
            return HacSolrIndexResponse.builder()
                    .ok(false)
                    .env(env)
                    .hacUrl(hacUrl)
                    .mode(mode)
                    .error(ex.getMessage())
                    .build();
        }
    }

    private String render(HacSolrIndexRequest safe) throws Exception {
        String template = new String(new ClassPathResource("hac/solr-index.groovy").getInputStream().readAllBytes(),
                StandardCharsets.UTF_8);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("mode", safe.getMode());
        List<String> codes = safe.getCronJobCodes() == null || safe.getCronJobCodes().isEmpty()
                ? DEFAULT_CRON_JOBS
                : safe.getCronJobCodes().stream().filter(StringUtils::hasText).map(String::trim).toList();
        payload.put("cronJobCodes", codes);
        payload.put("wait", safe.isWait());
        payload.put("waitSeconds", safe.getWaitSeconds() == null ? 300 : safe.getWaitSeconds());
        payload.put("pollMs", safe.getPollMs() == null ? 5000 : safe.getPollMs());
        String json = MAPPER.writeValueAsString(payload);
        String escaped = json.replace("\\", "\\\\").replace("'", "\\'");
        return template.replace("__PAYLOAD__", escaped);
    }

    private HacSolrIndexResponse parse(String env, String hacUrl, String mode, String output) {
        if (output != null && output.contains("ERROR=") && !output.contains("OK=SOLR_INDEX")) {
            boolean hasOk = OK.matcher(output).find();
            if (!hasOk) {
                return HacSolrIndexResponse.builder()
                        .ok(false)
                        .env(env)
                        .hacUrl(hacUrl)
                        .mode(mode)
                        .output(output)
                        .error(extractError(output))
                        .jobs(parseJobs(output))
                        .build();
            }
        }
        Matcher ok = OK.matcher(output == null ? "" : output);
        boolean success = false;
        if (ok.find()) {
            success = "SOLR_INDEX".equals(ok.group(1));
        }
        return HacSolrIndexResponse.builder()
                .ok(success)
                .env(env)
                .hacUrl(hacUrl)
                .mode(mode)
                .output(output)
                .error(success ? null : (output != null && output.contains("OK=SOLR_INDEX_PARTIAL")
                        ? "One or more indexer jobs did not finish cleanly"
                        : "Unexpected HAC output"))
                .jobs(parseJobs(output))
                .build();
    }

    private static List<Map<String, Object>> parseJobs(String output) {
        List<Map<String, Object>> jobs = new ArrayList<>();
        if (output == null) {
            return jobs;
        }
        Matcher m = CRON_LINE.matcher(output);
        while (m.find()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("code", m.group(1));
            row.put("status", m.group(2));
            row.put("result", m.group(3));
            if (m.group(4) != null) {
                row.put("waitDone", Boolean.parseBoolean(m.group(4)));
            }
            jobs.add(row);
        }
        return jobs;
    }

    private static String extractError(String output) {
        int i = output.indexOf("ERROR=");
        if (i < 0) {
            return "HAC error";
        }
        int end = output.indexOf('\n', i);
        String line = end < 0 ? output.substring(i + 6) : output.substring(i + 6, end);
        return line.trim();
    }
}
