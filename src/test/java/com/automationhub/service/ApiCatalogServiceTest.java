package com.automationhub.service;

import com.automationhub.dto.catalog.ApiCatalogFile;
import com.automationhub.dto.catalog.CatalogCollection;
import com.automationhub.dto.catalog.CatalogEnvironment;
import com.automationhub.dto.catalog.CatalogRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiCatalogServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void realCatalogJsonLoads() throws Exception {
        ApiCatalogFile loaded = new ObjectMapper().readValue(
                Path.of("src/main/resources/api-collections/catalog.json").toFile(),
                ApiCatalogFile.class
        );
        assertTrue(loaded.getCollections().size() >= 8);
        assertTrue(loaded.getCollections().stream().anyMatch(col -> "atlas".equals(col.getId())));
        assertTrue(loaded.getCollections().stream().anyMatch(col -> "trex-gql".equals(col.getId())));
    }

    @Test
    void hubAndOccFollowShopperJourneyFolderOrder() throws Exception {
        ApiCatalogFile loaded = new ObjectMapper().readValue(
                Path.of("src/main/resources/api-collections/catalog.json").toFile(),
                ApiCatalogFile.class
        );
        CatalogCollection hub = loaded.getCollections().stream()
                .filter(col -> "hub".equals(col.getId()))
                .findFirst()
                .orElseThrow();
        CatalogCollection occ = loaded.getCollections().stream()
                .filter(col -> "occ".equals(col.getId()))
                .findFirst()
                .orElseThrow();
        assertEquals(
                List.of("1. Token", "2. Search", "3. PDP", "4. Cart", "5. Flight & delivery", "6. Validate", "7. CR & SkyTrax", "8. Payment", "9. Hub"),
                folderOrder(hub)
        );
        assertEquals(
                List.of("1. Token", "2. Search", "3. PDP", "4. Cart", "5. Flight & delivery", "6. Validate", "7. CR & SkyTrax", "8. Payment"),
                folderOrder(occ)
        );
        assertTrue(occ.getRequests().stream().anyMatch(req -> "Product by code".equals(req.getName())));
        assertTrue(occ.getRequests().stream().anyMatch(req -> "Redeem SkyTrax voucher".equals(req.getName())));
        assertTrue(occ.getRequests().stream().anyMatch(req -> "2C2P callback (frontEndValidate)".equals(req.getName())));
        assertTrue(hub.getRequests().stream().anyMatch(req -> "/api/commerce/orders/place".equals(req.getPath())));
        assertEquals(
                List.of("ISC token", "WeChat token"),
                hub.getRequests().stream().filter(req -> "1. Token".equals(req.getFolder())).map(CatalogRequest::getName).toList()
        );
        assertEquals(
                List.of("ISC token", "WeChat token"),
                occ.getRequests().stream().filter(req -> "1. Token".equals(req.getFolder())).map(CatalogRequest::getName).toList()
        );
        assertTrue(hub.getRequests().stream().noneMatch(req -> req.getName().contains("profile") || req.getName().contains("Shopper profile")));
    }

    private static List<String> folderOrder(CatalogCollection collection) {
        return collection.getRequests().stream()
                .map(CatalogRequest::getFolder)
                .distinct()
                .toList();
    }

    @Test
    void saveUpdatesCatalogJson() throws Exception {
        Path file = tempDir.resolve("catalog.json");
        Files.writeString(file, """
                {
                  "version": 1,
                  "environments": [],
                  "collections": [
                    {
                      "id": "occ",
                      "name": "OCC",
                      "base_url": "{{occWs}}",
                      "kind": "proxy",
                      "requests": [
                        {
                          "id": "occ-search",
                          "name": "Search",
                          "method": "GET",
                          "path": "/cag/products/search",
                          "url": "{{occWs}}/cag/products/search"
                        }
                      ]
                    }
                  ]
                }
                """);
        ApiCatalogService service = new ApiCatalogService(new ObjectMapper(), file.toString());
        service.init();

        CatalogRequest update = new CatalogRequest();
        update.setUrl("{{occWs}}/cag/products/search?query={{search_query}}");
        update.setPath("{{occWs}}/cag/products/search?query={{search_query}}");
        update.setBody("{\"fields\":\"FULL\"}");
        service.upsertRequest("occ", withId(update, "occ-search"));

        CatalogCollection created = new CatalogCollection();
        created.setName("Atlas");
        created.setKind("proxy");
        service.upsertCollection(created);

        ApiCatalogFile saved = new ObjectMapper().readValue(file.toFile(), ApiCatalogFile.class);
        assertEquals("{{occWs}}/cag/products/search?query={{search_query}}", saved.getCollections().get(0).getRequests().get(0).getUrl());
        assertEquals("{\"fields\":\"FULL\"}", saved.getCollections().get(0).getRequests().get(0).getBody());
        assertEquals(2, saved.getCollections().size());
        assertTrue(saved.getCollections().stream().anyMatch(col -> "atlas".equals(col.getId())));
        assertTrue(Files.readString(file).contains("search_query"));
    }

    @Test
    void createEnvironmentFromNamePersists() throws Exception {
        ApiCatalogService service = serviceWithSeed();

        CatalogEnvironment incoming = new CatalogEnvironment();
        incoming.setName("WeChat UAT");
        incoming.setVariables(Map.of("occWs", "https://wechat.example"));
        CatalogEnvironment saved = service.upsertEnvironment(incoming);

        assertEquals("wechat-uat", saved.getId());
        ApiCatalogFile file = new ObjectMapper().readValue(tempDir.resolve("catalog.json").toFile(), ApiCatalogFile.class);
        assertEquals(1, file.getEnvironments().size());
        assertEquals("https://wechat.example", file.getEnvironments().get(0).getVariables().get("occWs"));
    }

    @Test
    void importMergesWithoutReplacingExistingRequests() throws Exception {
        ApiCatalogService service = serviceWithSeed();

        CatalogRequest extra = new CatalogRequest();
        extra.setName("Guest token");
        extra.setMethod("POST");
        extra.setPath("/authorizationserver/oauth/token");
        extra.setUrl("{{occWs}}/authorizationserver/oauth/token");

        CatalogCollection imported = new CatalogCollection();
        imported.setId("occ");
        imported.setName("OCC");
        imported.setRequests(List.of(extra));

        CatalogEnvironment env = new CatalogEnvironment();
        env.setName("SIT clone");
        env.setVariables(Map.of("occWs", "https://sit.example"));

        ApiCatalogFile incoming = new ApiCatalogFile();
        incoming.setCollections(List.of(imported));
        incoming.setEnvironments(List.of(env));
        service.importCatalog(incoming);

        ApiCatalogFile saved = new ObjectMapper().readValue(tempDir.resolve("catalog.json").toFile(), ApiCatalogFile.class);
        assertEquals(1, saved.getCollections().size());
        assertEquals(2, saved.getCollections().get(0).getRequests().size());
        assertTrue(saved.getCollections().get(0).getRequests().stream().anyMatch(req -> "Search".equals(req.getName())));
        assertTrue(saved.getCollections().get(0).getRequests().stream().anyMatch(req -> "Guest token".equals(req.getName())));
        assertEquals("sit-clone", saved.getEnvironments().get(0).getId());
    }

    private ApiCatalogService serviceWithSeed() throws Exception {
        Path file = tempDir.resolve("catalog.json");
        Files.writeString(file, """
                {
                  "version": 1,
                  "environments": [],
                  "collections": [
                    {
                      "id": "occ",
                      "name": "OCC",
                      "base_url": "{{occWs}}",
                      "kind": "proxy",
                      "requests": [
                        {
                          "id": "occ-search",
                          "name": "Search",
                          "method": "GET",
                          "path": "/cag/products/search",
                          "url": "{{occWs}}/cag/products/search"
                        }
                      ]
                    }
                  ]
                }
                """);
        ApiCatalogService service = new ApiCatalogService(new ObjectMapper(), file.toString());
        service.init();
        return service;
    }

    private static CatalogRequest withId(CatalogRequest request, String id) {
        request.setId(id);
        return request;
    }
}
