package com.automationhub.service;

import com.automationhub.dto.HacBcrsCronRequest;
import com.automationhub.dto.HacBcrsCronResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class HacBcrsCronService {

    public static final String DEFAULT_CRON = "0 0/5 * * * ?";
    public static final String DEFAULT_IMPEX = """
            UPDATE Offer;id[unique=true];eligibleForBcrs;bcrsDepositAmount;totalBcrsContainers
            ;46987539;true;1.00;10
            ;46987745;true;0.60;6
            ;46987420;true;1.20;12
            ;47000047;true;2.00;20
            ;47000365;true;0.20;2
            ;46987694;true;0.60;6
            ;46997754;true;0.20;2
            """;

    private static final Set<String> ACTIONS = Set.of("INSTALL", "SAVE_IMPEX", "RUN_NOW", "STATUS");

    private final HacGroovyRunner hacGroovyRunner;

    public String defaultImpex() {
        return DEFAULT_IMPEX;
    }

    public HacBcrsCronResponse preview(HacBcrsCronRequest request) {
        HacBcrsCronRequest normalized = normalize(request);
        return response(normalized, payload(normalized), null, null, true);
    }

    public HacBcrsCronResponse run(HacBcrsCronRequest request) {
        HacBcrsCronRequest normalized = normalize(request);
        String payload = payload(normalized);
        String hacUrl = hacGroovyRunner.resolveHacUrl(env(normalized), normalized.getHacUrl());
        log.info("HAC BCRS ImpEx action={} env={} hac={} job={}",
                normalized.getAction(), env(normalized), hacUrl, normalized.getCronJobCode());
        try {
            String output;
            if ("STATUS".equals(normalized.getAction())) {
                output = hacGroovyRunner.flexibleSearch(runFor(normalized, payload));
            } else if ("INSTALL".equals(normalized.getAction())) {
                try {
                    hacGroovyRunner.importImpex(runFor(normalized, removeLegacyScriptingImpex(normalized)));
                } catch (Exception ex) {
                    log.warn("Legacy ScriptingJob remove skipped: {}", ex.getMessage());
                }
                output = hacGroovyRunner.importImpex(runFor(normalized, payload));
            } else {
                output = hacGroovyRunner.importImpex(runFor(normalized, payload));
            }
            return response(normalized, payload, output, null, true);
        } catch (Exception ex) {
            log.error("HAC BCRS ImpEx failed: {}", ex.getMessage(), ex);
            return response(normalized, payload, null, ex.getMessage(), false);
        }
    }

    private HacGroovyRunner.Run runFor(HacBcrsCronRequest request, String payload) {
        return HacGroovyRunner.Run.builder()
                .env(env(request))
                .hacUrl(request.getHacUrl())
                .username(request.getHacUsername())
                .password(request.getHacPassword())
                .script(payload)
                .commit(payload.contains("#%"))
                .headless(request.isHeadless())
                .timeoutSeconds(timeout(request))
                .build();
    }

    private String payload(HacBcrsCronRequest request) {
        return switch (request.getAction()) {
            case "INSTALL" -> installImpex(request);
            case "SAVE_IMPEX" -> saveMediaImpex(request);
            case "STATUS" -> statusQuery(request);
            default -> offerImpex(request);
        };
    }

    private String offerImpex(HacBcrsCronRequest request) {
        return request.getImpex().trim() + "\n";
    }

    private String saveMediaImpex(HacBcrsCronRequest request) {
        return offerImpex(request) + "\n" + mediaBlock(request);
    }

    private String installImpex(HacBcrsCronRequest request) {
        String job = request.getCronJobCode();
        String user = request.getSessionUser();
        String cron = request.getCronExpression();
        boolean active = request.isActive();
        return offerImpex(request) + "\n"
                + mediaBlock(request) + "\n"
                + "INSERT_UPDATE ImpExImportCronJob; code[unique=true]; job(code); workMedia(code); enableCodeExecution[default=true]; locale(isoCode); sessionLanguage(isoCode); sessionUser(uid); active\n"
                + ";" + job + ";impexImportJob;hubBcrsFieldsImpexMedia;true;en;en;" + user + ";" + active + "\n\n"
                + "INSERT_UPDATE Trigger; cronJob(code)[unique=true]; cronExpression; active\n"
                + ";" + job + ";" + cron + ";" + active + "\n";
    }

    private String removeLegacyScriptingImpex(HacBcrsCronRequest request) {
        String cronJob = request.getCronJobCode();
        String scriptingJob = StringUtils.hasText(request.getJobCode()) ? request.getJobCode() : "hubBcrsFieldsJob";
        String impexScript = StringUtils.hasText(request.getImpexScriptCode())
                ? request.getImpexScriptCode() : "hubBcrsFieldsImpex";
        String jobScript = StringUtils.hasText(request.getJobScriptCode())
                ? request.getJobScriptCode() : "hubBcrsFieldsJobScript";
        return "REMOVE Trigger; cronJob(code)[unique=true]\n"
                + ";" + cronJob + "\n\n"
                + "REMOVE CronJob; code[unique=true]\n"
                + ";" + cronJob + "\n\n"
                + "REMOVE ScriptingJob; code[unique=true]\n"
                + ";" + scriptingJob + "\n\n"
                + "REMOVE Script; code[unique=true]\n"
                + ";" + impexScript + "\n"
                + ";" + jobScript + "\n";
    }

    private String mediaBlock(HacBcrsCronRequest request) {
        String b64 = Base64.getEncoder().encodeToString(offerImpex(request).getBytes(StandardCharsets.UTF_8));
        return """
                INSERT_UPDATE ImpExMedia; code[unique=true]; mime; realfilename; encoding
                #% afterEach: ((de.hybris.platform.impex.jalo.ImpExMedia)impex.getLastImportedItem()).setData(new java.io.DataInputStream(new java.io.ByteArrayInputStream(java.util.Base64.getDecoder().decode("__B64__"))));
                ; hubBcrsFieldsImpexMedia ; text/plain ; hub-bcrs-fields.impex ; UTF-8
                """.replace("__B64__", b64);
    }

    private String statusQuery(HacBcrsCronRequest request) {
        String code = request.getCronJobCode().replace("'", "");
        return "SELECT {c.code}, {c.active}, {c.status}, {c.result} "
                + "FROM {ImpExImportCronJob AS c} WHERE {c.code} = '" + code + "'";
    }

    private HacBcrsCronRequest normalize(HacBcrsCronRequest request) {
        HacBcrsCronRequest next = request == null ? new HacBcrsCronRequest() : request;
        String action = StringUtils.hasText(next.getAction())
                ? next.getAction().trim().toUpperCase(Locale.ROOT)
                : "STATUS";
        if (!ACTIONS.contains(action)) {
            throw new IllegalArgumentException("Unknown action: " + next.getAction()
                    + ". Use INSTALL, SAVE_IMPEX, RUN_NOW, or STATUS.");
        }
        next.setAction(action);
        if (!StringUtils.hasText(next.getImpex())) {
            next.setImpex(DEFAULT_IMPEX);
        }
        if (!StringUtils.hasText(next.getCronExpression())) {
            next.setCronExpression(DEFAULT_CRON);
        }
        if (!StringUtils.hasText(next.getCronJobCode())) {
            next.setCronJobCode("hubBcrsFieldsCronJob");
        }
        if (!StringUtils.hasText(next.getSessionUser())) {
            next.setSessionUser("admin");
        }
        if (!"STATUS".equals(action)
                && !next.getImpex().toUpperCase(Locale.ROOT).contains("UPDATE")
                && !next.getImpex().toUpperCase(Locale.ROOT).contains("INSERT")) {
            throw new IllegalArgumentException("ImpEx must contain UPDATE or INSERT rows for BCRS fields.");
        }
        return next;
    }

    private HacBcrsCronResponse response(HacBcrsCronRequest request, String payload,
                                         String output, String error, boolean ok) {
        return HacBcrsCronResponse.builder()
                .ok(ok && error == null)
                .env(env(request))
                .hacUrl(hacGroovyRunner.resolveHacUrl(env(request), request.getHacUrl()))
                .action(request.getAction())
                .commit(true)
                .cronJobCode(request.getCronJobCode())
                .cronExpression(request.getCronExpression())
                .impex(request.getImpex())
                .script(payload)
                .output(output)
                .error(error)
                .build();
    }

    private int timeout(HacBcrsCronRequest request) {
        int timeout = request.getTimeoutSeconds();
        if (timeout < 30) {
            return 120;
        }
        return Math.min(timeout, 300);
    }

    private String env(HacBcrsCronRequest request) {
        if (!StringUtils.hasText(request.getEnv())) {
            return "local";
        }
        return request.getEnv().trim().toLowerCase(Locale.ROOT);
    }
}
