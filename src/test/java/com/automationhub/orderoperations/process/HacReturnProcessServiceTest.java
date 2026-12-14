package com.automationhub.orderoperations.process;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class HacReturnProcessServiceTest {

    private final HacReturnProcessService service = new HacReturnProcessService(null, new ObjectMapper());

    @Test
    void nextActionAfterCsCancelEmailIsMerchantEmail() {
        assertEquals(
                "initiateMerchantEmail",
                service.nextActionAfterFailure("cagInitiatedOrderCancelEmail", List.of())
        );
    }

    @Test
    void nextActionUsesCurrentNodeWhenLastActionMissing() {
        assertEquals(
                "initiateMerchantEmail",
                service.nextActionAfterFailure(" ", List.of("cagInitiatedOrderCancelEmail"))
        );
    }

    @Test
    void nextActionSkipsWaitNodes() {
        assertEquals(
                "updateOrderStatusForRefund",
                service.nextActionAfterFailure("cagWaitForRefundInitiation", List.of())
        );
    }

    @Test
    void lastV4ActionHasNoNext() {
        assertNull(service.nextActionAfterFailure("sendReturnRequestToNEC", List.of()));
        assertNull(service.nextActionAfterFailure("", List.of()));
    }
}
