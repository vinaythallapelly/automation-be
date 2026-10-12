package com.automationhub.service;

import com.automationhub.dto.catalog.ApiCatalogFile;
import com.automationhub.dto.catalog.CatalogCollection;
import com.automationhub.dto.catalog.CatalogRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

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

    private static CatalogRequest withId(CatalogRequest request, String id) {
        request.setId(id);
        return request;
    }
}
