package com.automationhub.service;

import com.automationhub.dto.HacFilePayload;
import com.automationhub.dto.OrderFileHistoryEntry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderFileHistoryStoreTest {

    @TempDir
    Path temp;

    @Test
    void appendKeepsNewestPerKindAndDropsOldestAtCap() {
        OrderFileHistoryStore store = new OrderFileHistoryStore(new ObjectMapper(), temp);
        for (int i = 0; i < OrderFileHistoryStore.CAP_PER_KIND + 3; i++) {
            store.append("ORD" + i, "local", false, List.of(
                    HacFilePayload.builder().kind("TXT").name("sales-" + i + ".txt").s3("s3://txt/" + i).content("txt-" + i).bytes(10).build(),
                    HacFilePayload.builder().kind("SALES_CDI").name("sales-" + i + ".csv").s3("s3://cdi/" + i).content("cdi-" + i).bytes(10).build()
            ));
        }

        var listed = store.list();
        assertEquals(OrderFileHistoryStore.CAP_PER_KIND, listed.getCounts().get("txt"));
        assertEquals(OrderFileHistoryStore.CAP_PER_KIND, listed.getCounts().get("cdi"));
        assertEquals(OrderFileHistoryStore.CAP_PER_KIND * 2, listed.getFiles().size());
        assertEquals("ORD" + (OrderFileHistoryStore.CAP_PER_KIND + 2), listed.getFiles().get(0).getOrderCode());

        OrderFileHistoryEntry newestTxt = listed.getFiles().stream()
                .filter(file -> "txt".equals(file.getBucket()))
                .findFirst()
                .orElseThrow();
        assertTrue(store.get(newestTxt.getId()).orElseThrow().getContent().contains("txt-"));
        assertTrue(listed.getFiles().stream().noneMatch(file -> "ORD0".equals(file.getOrderCode())));
    }

    @Test
    void sameOrderCreatesNewHistoryRows() {
        OrderFileHistoryStore store = new OrderFileHistoryStore(new ObjectMapper(), temp);
        store.append("S2611050001", "sit", false, List.of(
                HacFilePayload.builder().kind("XML").name("a.xml").content("<a/>").build()));
        store.append("S2611050001", "sit", true, List.of(
                HacFilePayload.builder().kind("XML").name("b.xml").content("<b/>").build()));
        List<OrderFileHistoryEntry> files = new ArrayList<>(store.list().getFiles());
        assertEquals(2, files.size());
        assertEquals("S2611050001", files.get(0).getOrderCode());
        assertEquals("S2611050001", files.get(1).getOrderCode());
        assertTrue(files.get(0).isGenerate());
    }
}
