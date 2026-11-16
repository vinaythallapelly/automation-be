package com.automationhub.service;

import com.automationhub.commerce.OccHost;
import com.automationhub.config.CommerceProperties;
import com.automationhub.config.UatProperties;
import com.automationhub.dto.EnvironmentResponse;
import com.automationhub.dto.EnvironmentUpdateRequest;
import com.automationhub.dto.SystemSettingsResponse;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class HubSystemService {

    private static final Set<String> HIDDEN_ALIASES = Set.of("localhost", "uat2", "dev");
    private static final Map<String, String> ALIASES = Map.of(
            "local", "localhost",
            "uat", "uat2",
            "sit", "dev"
    );

    private final UatProperties uat;
    private final CommerceProperties commerce;
    private final EnvironmentOverrideStore overrideStore;

    @PostConstruct
    void applySavedOverrides() {
        overrideStore.load().forEach((id, override) -> {
            if (Boolean.TRUE.equals(override.getCustom()) && !commerce.getTargets().containsKey(id)) {
                commerce.getTargets().put(id, newTarget(id, override));
            }
            applyOverride(id, override);
        });
    }

    public List<EnvironmentResponse> environments() {
        List<EnvironmentResponse> items = new ArrayList<>();
        commerce.getTargets().forEach((id, target) -> {
            String key = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
            if (!StringUtils.hasText(key) || HIDDEN_ALIASES.contains(key)) {
                return;
            }
            applyOverride(key, overrideStore.get(key));
            items.add(toEnvironment(key, target));
        });
        if (items.isEmpty()) {
            items.add(EnvironmentResponse.builder()
                    .id("uat")
                    .name("UAT")
                    .slug("uat")
                    .baseUrl(uat.getStorefront().getBaseUrl())
                    .hacUrl(uat.getHac().getUrl())
                    .backofficeUrl(uat.getBackoffice().getUrl())
                    .commerceUrl(uat.getCommerce().getBaseUrl())
                    .status("online")
                    .description("iShop Changi UAT2 storefront, HAC, and Backoffice used by Playwright BCRS runs.")
                    .active(true)
                    .build());
        }
        return items;
    }

    public EnvironmentResponse create(EnvironmentUpdateRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Environment payload is required.");
        }
        String key = normalizeId(request.getId());
        if (HIDDEN_ALIASES.contains(key) || ALIASES.containsKey(key) || ALIASES.containsValue(key)) {
            throw new IllegalArgumentException("Reserved environment id: " + key);
        }
        if (commerce.getTargets().containsKey(key)) {
            throw new IllegalArgumentException("Environment already exists: " + key);
        }
        if (!StringUtils.hasText(request.getCommerceUrl())) {
            throw new IllegalArgumentException("OCC URL is required.");
        }
        validateUrl("Storefront", request.getBaseUrl());
        validateUrl("HAC", request.getHacUrl());
        validateUrl("Backoffice", request.getBackofficeUrl());
        validateUrl("Commerce", request.getCommerceUrl());
        if (!OccHost.isOcc(request.getCommerceUrl())) {
            throw new IllegalArgumentException("OCC must be an api-sap-* host or local Hybris, not HAC/Backoffice.");
        }
        EnvironmentOverrideStore.Override saved = overrideStore.saveCustom(key, request);
        commerce.getTargets().put(key, newTarget(key, saved));
        applyOverride(key, saved);
        return toEnvironment(key, commerce.getTargets().get(key));
    }

    public EnvironmentResponse update(String id, EnvironmentUpdateRequest request) {
        if (!StringUtils.hasText(id)) {
            throw new IllegalArgumentException("Environment id is required.");
        }
        String key = id.trim().toLowerCase(Locale.ROOT);
        CommerceProperties.Target target = commerce.getTargets().get(key);
        if (target == null || HIDDEN_ALIASES.contains(key)) {
            throw new IllegalArgumentException("Unknown environment: " + id);
        }
        validateUrl("Storefront", request.getBaseUrl());
        validateUrl("HAC", request.getHacUrl());
        validateUrl("Backoffice", request.getBackofficeUrl());
        validateUrl("Commerce", request.getCommerceUrl());
        EnvironmentOverrideStore.Override saved = overrideStore.save(key, request);
        applyOverride(key, saved);
        return toEnvironment(key, target);
    }

    private void applyOverride(String id, EnvironmentOverrideStore.Override override) {
        if (override == null) {
            return;
        }
        applyToTarget(id, override);
        String alias = ALIASES.get(id);
        if (StringUtils.hasText(alias)) {
            applyToTarget(alias, override);
        }
        if ("uat".equals(id)) {
            if (StringUtils.hasText(override.getStorefrontUrl())) {
                uat.getStorefront().setBaseUrl(trimSlash(override.getStorefrontUrl()));
            }
            if (StringUtils.hasText(override.getHacUrl())) {
                uat.getHac().setUrl(trimSlash(override.getHacUrl()));
            }
            if (StringUtils.hasText(override.getBackofficeUrl())) {
                uat.getBackoffice().setUrl(trimSlash(override.getBackofficeUrl()));
            }
            if (StringUtils.hasText(override.getCommerceUrl())) {
                uat.getCommerce().setBaseUrl(trimSlash(override.getCommerceUrl()));
            }
        }
    }

    private void applyToTarget(String id, EnvironmentOverrideStore.Override override) {
        CommerceProperties.Target target = commerce.getTargets().get(id);
        if (target == null) {
            return;
        }
        if (StringUtils.hasText(override.getName())) {
            target.setName(override.getName());
        }
        if (StringUtils.hasText(override.getStorefrontUrl())) {
            target.setStorefrontUrl(trimSlash(override.getStorefrontUrl()));
        }
        if (StringUtils.hasText(override.getHacUrl())) {
            target.setHacUrl(trimSlash(override.getHacUrl()));
        }
        if (StringUtils.hasText(override.getBackofficeUrl())) {
            target.setBackofficeUrl(trimSlash(override.getBackofficeUrl()));
        }
        if (StringUtils.hasText(override.getCommerceUrl())) {
            String nextHost = trimSlash(override.getCommerceUrl());
            if (OccHost.isOcc(nextHost)) {
                rewriteHost(target, target.getHostBase(), nextHost);
                target.setHostBase(nextHost);
            }
        }
        OccHost.apply(id, target);
    }

    private void rewriteHost(CommerceProperties.Target target, String previousHost, String nextHost) {
        if (!StringUtils.hasText(previousHost) || !StringUtils.hasText(nextHost) || previousHost.equals(nextHost)) {
            return;
        }
        String from = trimSlash(previousHost);
        target.setTokenUrl(rewrite(target.getTokenUrl(), from, nextHost));
        target.setWechatTokenUrl(rewrite(target.getWechatTokenUrl(), from, nextHost));
    }

    private String rewrite(String value, String from, String to) {
        if (!StringUtils.hasText(value) || !value.startsWith(from)) {
            return value;
        }
        return to + value.substring(from.length());
    }

    private EnvironmentResponse toEnvironment(String id, CommerceProperties.Target target) {
        boolean uatEnv = "uat".equals(id);
        String host = StringUtils.hasText(target.getHostBase()) ? trimSlash(target.getHostBase()) : "";
        String storefront = first(
                target.getStorefrontUrl(),
                uatEnv ? uat.getStorefront().getBaseUrl() : null,
                "local".equals(id) ? "https://dev.ishopchangi.com" : host
        );
        String hac = first(
                target.getHacUrl(),
                uatEnv ? uat.getHac().getUrl() : null,
                "local".equals(id) ? "https://dev.ishopchangi.com/hac" : host + "/hac"
        );
        String backoffice = first(
                target.getBackofficeUrl(),
                uatEnv ? uat.getBackoffice().getUrl() : null,
                "local".equals(id) ? "https://dev.ishopchangi.com/backoffice" : host + "/backoffice"
        );
        String name = StringUtils.hasText(target.getName()) ? target.getName() : id.toUpperCase(Locale.ROOT);
        EnvironmentOverrideStore.Override override = overrideStore.get(id);
        String description = override != null && StringUtils.hasText(override.getDescription())
                ? override.getDescription()
                : switch (id) {
                    case "local" -> "Local Hybris OCC on this machine. Header, login, search, cart, checkout, and orders all use this target.";
                    case "uat" -> "UAT OCC (api-sap-uat) and UAT2 storefront. Playwright BCRS runs use this environment.";
                    case "sit" -> "DEV/SIT OCC (api-sap-dev). Commerce login and order process follow this target.";
                    default -> "Commerce OCC target " + host;
                };
        return EnvironmentResponse.builder()
                .id(id)
                .name(name)
                .slug(id)
                .baseUrl(storefront)
                .hacUrl(hac)
                .backofficeUrl(backoffice)
                .commerceUrl(host)
                .status("online")
                .description(description)
                .active(true)
                .wechatEnabled(target.isWechatEnabled())
                .custom(override != null && Boolean.TRUE.equals(override.getCustom()))
                .build();
    }

    private String normalizeId(String raw) {
        if (!StringUtils.hasText(raw)) {
            throw new IllegalArgumentException("Environment id is required (used as the dropdown slug).");
        }
        String key = raw.trim().toLowerCase(Locale.ROOT);
        if (!key.matches("[a-z][a-z0-9-]{0,31}")) {
            throw new IllegalArgumentException("Environment id must start with a letter and use only lowercase letters, numbers, and hyphens.");
        }
        return key;
    }

    private CommerceProperties.Target newTarget(String id, EnvironmentOverrideStore.Override override) {
        CommerceProperties.Target target = new CommerceProperties.Target();
        CommerceProperties.Target template = templateFor(override == null ? null : override.getCommerceUrl());
        if (template != null) {
            target.setClientId(template.getClientId());
            target.setClientSecret(template.getClientSecret());
            target.setWechatEnabled(template.isWechatEnabled());
            target.setWechatClientId(template.getWechatClientId());
            target.setWechatClientSecret(template.getWechatClientSecret());
            target.setCiamLoginUrl(template.getCiamLoginUrl());
            target.setPreferRedirect(template.getPreferRedirect());
            target.setSite(template.getSite());
            target.setWsPath(template.getWsPath());
            target.setLang(template.getLang());
            target.setDefaultFields(template.getDefaultFields());
        }
        String host = trimSlash(override != null ? override.getCommerceUrl() : null);
        target.setName(override != null && StringUtils.hasText(override.getName())
                ? override.getName()
                : id.toUpperCase(Locale.ROOT));
        target.setHostBase(host);
        if (StringUtils.hasText(host)) {
            target.setTokenUrl(host + "/defaultauthorizationserver/oauth/token");
            target.setWechatTokenUrl(host + "/authorizationserver/oauth/token");
        }
        if (override != null) {
            if (StringUtils.hasText(override.getHacUrl())) {
                target.setHacUrl(trimSlash(override.getHacUrl()));
            }
            if (StringUtils.hasText(override.getStorefrontUrl())) {
                target.setStorefrontUrl(trimSlash(override.getStorefrontUrl()));
            }
            if (StringUtils.hasText(override.getBackofficeUrl())) {
                target.setBackofficeUrl(trimSlash(override.getBackofficeUrl()));
            }
        }
        OccHost.apply(id, target);
        return target;
    }

    private CommerceProperties.Target templateFor(String commerceUrl) {
        String host = commerceUrl == null ? "" : commerceUrl.toLowerCase(Locale.ROOT);
        String preferred = host.contains("api-sap-uat") ? "uat"
                : host.contains("localhost") || host.contains("127.0.0.1") ? "local"
                : "sit";
        CommerceProperties.Target match = commerce.getTargets().get(preferred);
        if (match != null) {
            return match;
        }
        return commerce.getTargets().values().stream().findFirst().orElse(null);
    }

    private void validateUrl(String label, String value) {
        if (!StringUtils.hasText(value)) {
            return;
        }
        String url = value.trim().toLowerCase(Locale.ROOT);
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            throw new IllegalArgumentException(label + " must start with http:// or https://");
        }
    }

    private String first(String... values) {
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return trimSlash(value);
            }
        }
        return "";
    }

    private String trimSlash(String value) {
        if (!StringUtils.hasText(value)) {
            return "";
        }
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    public SystemSettingsResponse settings() {
        return SystemSettingsResponse.builder()
                .playwrightHeadless(uat.isPlaywrightHeadless())
                .playwrightSlowMo(uat.getPlaywrightSlowMo())
                .playwrightEvidencePauseMs(uat.getPlaywrightEvidencePauseMs())
                .storefrontBaseUrl(uat.getStorefront().getBaseUrl())
                .hacUrl(uat.getHac().getUrl())
                .build();
    }
}
