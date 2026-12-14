package com.automationhub.orderoperations.batch;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlaceOrderEvidenceStoreTest {

    @TempDir
    Path temp;

    @Test
    void writeThenListAndLoadKeepsOrderCodeAndStatus() {
        PlaceOrderEvidenceStore store = new PlaceOrderEvidenceStore(new ObjectMapper(), temp);
        PlaceOrderModels.BatchStatus job = new PlaceOrderModels.BatchStatus();
        job.setJobId("po-abc123");
        job.setStatus("done");
        job.setEnv("uat");
        job.setStartedAt("2026-10-29T06:15:00Z");
        job.setFinishedAt("2026-10-29T06:16:10Z");
        job.setCompleted(1);
        job.setFailed(0);
        job.setOrderCount(1);
        job.setMessage("1 placed, 0 failed.");
        PlaceOrderModels.SessionStatus session = new PlaceOrderModels.SessionStatus();
        session.setIndex(1);
        session.setEmail("v9vi99@gmail.com");
        session.setStatus("ok");
        session.setOrderCode("CAG12345678");
        session.getSteps().add("Logged in");
        job.getSessions().add(session);

        store.write(job);

        List<PlaceOrderModels.JobSummary> history = store.list();
        assertEquals(1, history.size());
        assertEquals("po-abc123", history.get(0).getJobId());
        assertEquals("done", history.get(0).getStatus());
        assertEquals(List.of("v9vi99@gmail.com"), history.get(0).getEmails());
        assertEquals(List.of("CAG12345678"), history.get(0).getOrderCodes());

        PlaceOrderModels.BatchStatus loaded = store.load("po-abc123").orElseThrow();
        assertEquals("done", loaded.getStatus());
        assertEquals(1, loaded.getSessions().size());
        assertEquals("CAG12345678", loaded.getSessions().get(0).getOrderCode());
        assertTrue(loaded.getSessions().get(0).getSteps().contains("Logged in"));
    }

    @Test
    void recipeIsSavedWithoutPasswordAndSupportsRerun() {
        PlaceOrderEvidenceStore store = new PlaceOrderEvidenceStore(new ObjectMapper(), temp);
        PlaceOrderModels.BatchRequest request = new PlaceOrderModels.BatchRequest();
        request.setEnv("uat");
        PlaceOrderModels.OrderSpec order = new PlaceOrderModels.OrderSpec();
        order.setEmail("v9vi99@gmail.com");
        order.setPassword("secret");
        PlaceOrderModels.ConsignmentSpec consignment = new PlaceOrderModels.ConsignmentSpec();
        consignment.setCheckoutType("LANDSIDE");
        PlaceOrderModels.ProductSpec product = new PlaceOrderModels.ProductSpec();
        product.setCode("10000001");
        product.setOfferCode("offer_1");
        product.setQty(1);
        consignment.getProducts().add(product);
        order.getConsignments().add(consignment);
        request.getOrders().add(order);

        PlaceOrderModels.BatchStatus job = new PlaceOrderModels.BatchStatus();
        job.setJobId("po-rerun1");
        job.setStatus("done");
        job.setStartedAt("2026-10-29T08:00:00Z");
        job.setRecipe(PlaceOrderRecipe.sanitize(new ObjectMapper(), request));
        store.write(job);

        PlaceOrderModels.BatchRequest recipe = store.loadRecipe("po-rerun1").orElseThrow();
        assertEquals("v9vi99@gmail.com", recipe.getOrders().get(0).getEmail());
        assertTrue(recipe.getOrders().get(0).getPassword() == null || recipe.getOrders().get(0).getPassword().isBlank());
        assertEquals("10000001", recipe.getOrders().get(0).getConsignments().get(0).getProducts().get(0).getCode());
        assertTrue(store.list().get(0).isCanRerun());

        store.delete("po-rerun1");
        assertTrue(store.list().isEmpty());
    }
}
