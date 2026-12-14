package com.automationhub.service;

import com.automationhub.commerce.CommerceProperties;
import com.automationhub.config.UatProperties;
import com.automationhub.dto.EnvironmentResponse;
import com.automationhub.dto.EnvironmentUpdateRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HubSystemServiceTest {

    @TempDir
    Path temp;

    @Test
    void saveUpdatesListedUrlsAndSurvivesReload() {
        CommerceProperties commerce = new CommerceProperties();
        CommerceProperties.Target local = new CommerceProperties.Target();
        local.setName("Local Hybris (localhost:9002)");
        local.setHostBase("https://localhost:9002");
        local.setHacUrl("https://dev.ishopchangi.com/hac");
        commerce.getTargets().put("local", local);
        commerce.getTargets().put("localhost", copy(local));

        EnvironmentOverrideStore store = new EnvironmentOverrideStore(new ObjectMapper(), temp.resolve("overrides.json"));
        HubSystemService service = new HubSystemService(new UatProperties(), commerce, store);

        EnvironmentUpdateRequest request = new EnvironmentUpdateRequest();
        request.setName("Local Hybris");
        request.setDescription("Edited local");
        request.setBaseUrl("https://dev.ishopchangi.com/");
        request.setHacUrl("https://custom.example/hac");
        request.setBackofficeUrl("https://custom.example/backoffice");
        request.setCommerceUrl("https://localhost:9003");

        EnvironmentResponse saved = service.update("local", request);
        assertEquals("https://custom.example/hac", saved.getHacUrl());
        assertEquals("https://localhost:9003", saved.getCommerceUrl());
        assertEquals("https://custom.example/hac", commerce.getTargets().get("local").getHacUrl());
        assertEquals("https://localhost:9003", commerce.getTargets().get("localhost").getHostBase());

        HubSystemService reloaded = new HubSystemService(new UatProperties(), newCommerce(), store);
        reloaded.applySavedOverrides();
        EnvironmentResponse listed = reloaded.environments().stream()
                .filter(item -> "local".equals(item.getId()))
                .findFirst()
                .orElseThrow();
        assertEquals("https://custom.example/hac", listed.getHacUrl());
        assertEquals("https://dev.ishopchangi.com", listed.getBaseUrl());
        assertEquals("Edited local", listed.getDescription());
    }

    @Test
    void hacHostIsNotUsedAsOcc() {
        CommerceProperties commerce = new CommerceProperties();
        CommerceProperties.Target sit = new CommerceProperties.Target();
        sit.setName("DEV/SIT");
        sit.setHostBase("https://api-sap-dev.ishopchangi.com");
        sit.setTokenUrl("https://api-sap-dev.ishopchangi.com/defaultauthorizationserver/oauth/token");
        commerce.getTargets().put("sit", sit);

        EnvironmentOverrideStore store = new EnvironmentOverrideStore(new ObjectMapper(), temp.resolve("overrides.json"));
        HubSystemService service = new HubSystemService(new UatProperties(), commerce, store);

        EnvironmentUpdateRequest request = new EnvironmentUpdateRequest();
        request.setHacUrl("https://sb-commerce-dev.ishopchangi.com/hac");
        request.setBackofficeUrl("https://sb-commerce-dev.ishopchangi.com/backoffice");
        request.setCommerceUrl("https://sb-commerce-dev.ishopchangi.com");
        request.setBaseUrl("https://dev.ishopchangi.com");

        EnvironmentResponse saved = service.update("sit", request);
        assertEquals("https://sb-commerce-dev.ishopchangi.com/hac", saved.getHacUrl());
        assertEquals("https://api-sap-dev.ishopchangi.com", saved.getCommerceUrl());
        assertEquals("https://api-sap-dev.ishopchangi.com", sit.getHostBase());
    }

    @Test
    void createCustomEnvironmentAppearsInListAndSurvivesReload() {
        CommerceProperties commerce = new CommerceProperties();
        CommerceProperties.Target sit = new CommerceProperties.Target();
        sit.setName("DEV/SIT");
        sit.setHostBase("https://api-sap-dev.ishopchangi.com");
        sit.setTokenUrl("https://api-sap-dev.ishopchangi.com/defaultauthorizationserver/oauth/token");
        sit.setClientId("cag_trusted_client");
        commerce.getTargets().put("sit", sit);

        EnvironmentOverrideStore store = new EnvironmentOverrideStore(new ObjectMapper(), temp.resolve("overrides.json"));
        HubSystemService service = new HubSystemService(new UatProperties(), commerce, store);

        EnvironmentUpdateRequest request = new EnvironmentUpdateRequest();
        request.setId("lab");
        request.setName("Lab OCC");
        request.setDescription("Custom lab target");
        request.setBaseUrl("https://dev.ishopchangi.com");
        request.setHacUrl("https://sb-commerce-dev.ishopchangi.com/hac");
        request.setBackofficeUrl("https://sb-commerce-dev.ishopchangi.com/backoffice");
        request.setCommerceUrl("https://api-sap-dev.ishopchangi.com");

        EnvironmentResponse created = service.create(request);
        assertEquals("lab", created.getId());
        assertEquals("Lab OCC", created.getName());
        assertEquals(true, created.isCustom());
        assertEquals("https://api-sap-dev.ishopchangi.com", created.getCommerceUrl());
        assertEquals("https://api-sap-dev.ishopchangi.com/defaultauthorizationserver/oauth/token",
                commerce.getTargets().get("lab").getTokenUrl());

        CommerceProperties reloadedCommerce = new CommerceProperties();
        reloadedCommerce.getTargets().put("sit", sit);
        HubSystemService reloaded = new HubSystemService(new UatProperties(), reloadedCommerce, store);
        reloaded.applySavedOverrides();
        EnvironmentResponse listed = reloaded.environments().stream()
                .filter(item -> "lab".equals(item.getId()))
                .findFirst()
                .orElseThrow();
        assertEquals("Lab OCC", listed.getName());
        assertEquals("https://api-sap-dev.ishopchangi.com", listed.getCommerceUrl());
        assertEquals("cag_trusted_client", reloadedCommerce.require("lab").getClientId());
    }

    private CommerceProperties newCommerce() {
        CommerceProperties commerce = new CommerceProperties();
        CommerceProperties.Target local = new CommerceProperties.Target();
        local.setName("Local Hybris (localhost:9002)");
        local.setHostBase("https://localhost:9002");
        commerce.getTargets().put("local", local);
        return commerce;
    }

    private CommerceProperties.Target copy(CommerceProperties.Target source) {
        CommerceProperties.Target copy = new CommerceProperties.Target();
        copy.setName(source.getName());
        copy.setHostBase(source.getHostBase());
        copy.setHacUrl(source.getHacUrl());
        return copy;
    }
}
