package com.automationhub.service;

import com.automationhub.atlas.AtlasRewardsService;
import com.automationhub.dto.HacInspectorResponse;
import com.automationhub.dto.HacRewardsInspectorRequest;
import com.automationhub.rewards.RewardsUserStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class HacRewardsInspectorService {

    private final HacGroovyRunner hacGroovyRunner;
    private final HacInspectorOutputParser parser;
    private final AtlasRewardsService atlasRewardsService;
    private final RewardsUserStore rewardsUserStore;

    public HacInspectorResponse run(HacRewardsInspectorRequest request) {
        HacRewardsInspectorRequest safe = request == null ? new HacRewardsInspectorRequest() : request;
        if (!hasLookup(safe)) {
            throw new IllegalArgumentException("Email, CIAM uid or CR card number is required.");
        }
        String env = StringUtils.hasText(safe.getEnv()) ? safe.getEnv().trim().toLowerCase(Locale.ROOT) : "local";
        String email = firstText(safe.getEmail(), emailIf(safe.getLookup()));
        String ciam = firstText(safe.getCiamUid());
        String card = firstText(safe.getCardNumber());
        String hacUrl = hacGroovyRunner.resolveHacUrl(env, safe.getHacUrl());
        String script = null;
        String output = "";
        Map<String, Object> hacSnapshot = Map.of();

        if (needsHac(email, ciam, card)) {
            script = loadScript(safe);
            try {
                output = hacGroovyRunner.execute(HacGroovyRunner.Run.builder()
                        .env(env)
                        .hacUrl(safe.getHacUrl())
                        .username(safe.getHacUsername())
                        .password(safe.getHacPassword())
                        .script(script)
                        .commit(false)
                        .headless(safe.isHeadless())
                        .timeoutSeconds(120)
                        .build());
                hacSnapshot = parser.parse(output);
                String hacError = parser.errorOf(hacSnapshot, output);
                if (hacError != null) {
                    return HacInspectorResponse.builder()
                            .ok(false)
                            .env(env)
                            .hacUrl(hacUrl)
                            .script(script)
                            .output(output)
                            .snapshot(hacSnapshot.isEmpty() ? Map.of() : hacSnapshot)
                            .error(hacError)
                            .build();
                }
                email = firstText(email, text(hacSnapshot.get("email")));
                ciam = firstText(ciam, text(hacSnapshot.get("ciamUID")), text(hacSnapshot.get("changiRewards")), text(hacSnapshot.get("uid")));
                card = firstText(card, text(hacSnapshot.get("cardNumber")));
            } catch (Exception ex) {
                log.error("Rewards HAC lookup failed: {}", ex.getMessage(), ex);
                return HacInspectorResponse.builder()
                        .ok(false)
                        .env(env)
                        .hacUrl(hacUrl)
                        .script(script)
                        .error(ex.getMessage())
                        .build();
            }
        }

        try {
            Map<String, Object> atlas = atlasRewardsService.inspect(ciam, card, email);
            Map<String, Object> snapshot = merge(hacSnapshot, atlas, email, ciam, card);
            rewardsUserStore.remember(
                    text(snapshot.get("email")),
                    text(snapshot.get("ciamUID")),
                    text(snapshot.get("cardNumber")));
            String error = text(snapshot.get("error"));
            return HacInspectorResponse.builder()
                    .ok(!StringUtils.hasText(error))
                    .env(env)
                    .hacUrl(hacUrl)
                    .script(script)
                    .output(output)
                    .snapshot(snapshot)
                    .error(StringUtils.hasText(error) ? error : null)
                    .build();
        } catch (Exception ex) {
            log.error("Rewards Atlas inspect failed: {}", ex.getMessage(), ex);
            return HacInspectorResponse.builder()
                    .ok(false)
                    .env(env)
                    .hacUrl(hacUrl)
                    .script(script)
                    .output(output)
                    .snapshot(hacSnapshot)
                    .error(ex.getMessage())
                    .build();
        }
    }

    String loadScript(HacRewardsInspectorRequest request) {
        try (var in = new ClassPathResource("hac/rewards-inspector.groovy").getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("__LOOKUP__", groovyString(firstText(request.getEmail(), request.getLookup())))
                    .replace("__CIAM_UID__", groovyString(request.getCiamUid()))
                    .replace("__CARD_NUMBER__", groovyString(request.getCardNumber()));
        } catch (Exception ex) {
            throw new RuntimeException("Could not load rewards-inspector.groovy", ex);
        }
    }

    static boolean hasLookup(HacRewardsInspectorRequest request) {
        return request != null && (StringUtils.hasText(request.getLookup())
                || StringUtils.hasText(request.getEmail())
                || StringUtils.hasText(request.getCiamUid())
                || StringUtils.hasText(request.getCardNumber()));
    }

    static boolean needsHac(String email, String ciam, String card) {
        return !StringUtils.hasText(card) && (StringUtils.hasText(email) || StringUtils.hasText(ciam));
    }

    private static Map<String, Object> merge(Map<String, Object> hac, Map<String, Object> atlas,
                                             String email, String ciam, String card) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        if (hac != null) {
            snapshot.putAll(hac);
        }
        if (atlas != null) {
            snapshot.putAll(atlas);
        }
        snapshot.put("email", firstText(text(snapshot.get("email")), email));
        snapshot.put("ciamUID", firstText(text(snapshot.get("ciamUID")), ciam));
        snapshot.put("cardNumber", firstText(text(snapshot.get("cardNumber")), card));
        snapshot.remove("error");
        if (atlas != null && StringUtils.hasText(text(atlas.get("error")))
                && snapshot.get("crPoints") instanceof Map<?, ?> cr && cr.isEmpty()
                && snapshot.get("skyTrax") instanceof Map<?, ?> sky && sky.isEmpty()) {
            snapshot.put("error", atlas.get("error"));
        }
        return snapshot;
    }

    private static String emailIf(String lookup) {
        return StringUtils.hasText(lookup) && lookup.contains("@") ? lookup.trim() : "";
    }

    private static String firstText(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (StringUtils.hasText(value) && !"null".equals(value)) {
                return value.trim();
            }
        }
        return "";
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static String groovyString(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "";
        }
        return raw.trim().replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
