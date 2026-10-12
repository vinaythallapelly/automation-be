package com.automationhub.service;

import com.automationhub.config.CommerceProperties;
import com.automationhub.config.UatProperties;
import com.automationhub.dto.EnvironmentResponse;
import com.automationhub.dto.SystemSettingsResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class HubSystemService {

    private static final Set<String> HIDDEN_ALIASES = Set.of("localhost", "uat2", "dev");

    private final UatProperties uat;
    private final CommerceProperties commerce;

    public List<EnvironmentResponse> environments() {
        List<EnvironmentResponse> items = new ArrayList<>();
        commerce.getTargets().forEach((id, target) -> {
            String key = id == null ? "" : id.trim().toLowerCase();
            if (!StringUtils.hasText(key) || HIDDEN_ALIASES.contains(key)) {
                return;
            }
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

    private EnvironmentResponse toEnvironment(String id, CommerceProperties.Target target) {
        boolean uatEnv = "uat".equals(id);
        String host = StringUtils.hasText(target.getHostBase()) ? trimSlash(target.getHostBase()) : "";
        String storefront = uatEnv
                ? uat.getStorefront().getBaseUrl()
                : "local".equals(id) ? "https://dev.ishopchangi.com" : host;
        String hac = StringUtils.hasText(target.getHacUrl())
                ? trimSlash(target.getHacUrl())
                : (uatEnv ? uat.getHac().getUrl() : host + "/hac");
        String backoffice = uatEnv ? uat.getBackoffice().getUrl() : host + "/backoffice";
        if ("local".equals(id)) {
            hac = "https://dev.ishopchangi.com/hac";
            backoffice = "https://dev.ishopchangi.com/backoffice";
        }
        String name = StringUtils.hasText(target.getName()) ? target.getName() : id.toUpperCase();
        String description = switch (id) {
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
                .build();
    }

    private String trimSlash(String value) {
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
