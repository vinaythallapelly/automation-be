package com.automationhub.service;

import com.automationhub.config.CommerceProperties;
import com.automationhub.config.UatCredentialResolver;
import com.automationhub.config.UatProperties;
import com.automationhub.dto.simulator.SimulatorCancelLineInput;
import com.automationhub.dto.simulator.SimulatorCancellationInput;
import com.automationhub.dto.simulator.SimulatorConsignmentInput;
import com.automationhub.dto.simulator.SimulatorProductInput;
import com.automationhub.dto.simulator.SimulatorRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HacSimulatorServiceTest {

    @Test
    void previewEmbedsBase64InputAndSkipsS3Writer() {
        HacSimulatorService service = service();
        SimulatorRequest request = dummy();
        request.setOutputs(List.of("XML_SALES", "MSR"));
        String script = service.preview(request).getScript();
        assertTrue(script.contains("SIM_JSON_B64"));
        assertFalse(script.contains("fileWriter"));
        assertTrue(script.contains("memory://"));
        assertFalse(script.contains("__SIM_JSON_B64__"));
        String b64 = script.replaceAll("(?s).*@Field String SIM_JSON_B64 = \"([^\"]+)\".*", "$1");
        String json = new String(Base64.getDecoder().decode(b64), StandardCharsets.UTF_8);
        assertTrue(json.contains("DEPARTURE"));
        assertTrue(json.contains("mp001"));
    }

    @Test
    void dummyNeedsUserAndCheckoutBeforeProducts() {
        HacSimulatorService service = service();
        SimulatorRequest request = new SimulatorRequest();
        request.setOutputs(List.of("XML_SALES"));
        assertThrows(IllegalArgumentException.class, () -> service.preview(request));
        request.setUserUid("okta|user");
        assertThrows(IllegalArgumentException.class, () -> service.preview(request));
    }

    @Test
    void refundNeedsCancellationOnDummy() {
        HacSimulatorService service = service();
        SimulatorRequest request = dummy();
        request.setOutputs(List.of("XML_REFUND"));
        assertThrows(IllegalArgumentException.class, () -> service.preview(request));
        SimulatorCancellationInput cancel = new SimulatorCancellationInput();
        cancel.setSource("SAP");
        cancel.setMode("full");
        request.setCancellations(List.of(cancel));
        assertTrue(service.preview(request).isOk());
    }

    @Test
    void realOrderSkipsDummyConsignments() {
        HacSimulatorService service = service();
        SimulatorRequest request = new SimulatorRequest();
        request.setOrderCode("AC2610160023");
        request.setOutputs(List.of("MSR", "SDR"));
        String json = decoded(service.preview(request).getScript());
        assertTrue(json.contains("AC2610160023"));
    }

    @Test
    void dummyPaymentAndMultipleCancellationsAreEncoded() {
        HacSimulatorService service = service();
        SimulatorRequest request = dummy();
        request.setPaymentType("creditcard");
        request.setOutputs(List.of("XML_SALES", "TXT_REFUND"));
        SimulatorCancellationInput sap = new SimulatorCancellationInput();
        sap.setSource("SAP");
        sap.setMode("full");
        SimulatorCancellationInput cs = new SimulatorCancellationInput();
        cs.setSource("CS");
        cs.setMode("partial");
        SimulatorCancelLineInput line = new SimulatorCancelLineInput();
        line.setProductCode("mp001");
        line.setQty(1);
        cs.setLines(List.of(line));
        request.setCancellations(List.of(sap, cs));
        String json = decoded(service.preview(request).getScript());
        assertTrue(json.contains("creditcard"));
        assertTrue(json.contains("\"SAP\""));
        assertTrue(json.contains("\"CS\""));
        assertTrue(json.contains("partial"));
        assertTrue(service.preview(request).getScript().contains("Dummy 2C2P/creditcard PaymentInfo"));
    }

    @Test
    void typesIncludeSdrAndMsr() {
        var types = service().types();
        assertTrue(types.stream().anyMatch(item -> "SDR".equals(item.getId())));
        assertTrue(types.stream().anyMatch(item -> "MSR".equals(item.getId())));
        assertTrue(types.stream().anyMatch(item -> "XML_SALES".equals(item.getId())));
    }

    private String decoded(String script) {
        String b64 = script.replaceAll("(?s).*@Field String SIM_JSON_B64 = \"([^\"]+)\".*", "$1");
        return new String(Base64.getDecoder().decode(b64), StandardCharsets.UTF_8);
    }

    private SimulatorRequest dummy() {
        SimulatorRequest request = new SimulatorRequest();
        request.setUserUid("okta|tester");
        SimulatorConsignmentInput consignment = new SimulatorConsignmentInput();
        consignment.setCheckoutType("DEPARTURE");
        consignment.setFlightNumber("SQ322");
        SimulatorProductInput product = new SimulatorProductInput();
        product.setCode("mp001");
        product.setQty(3);
        consignment.setProducts(List.of(product));
        request.setConsignments(List.of(consignment));
        return request;
    }

    private HacSimulatorService service() {
        return new HacSimulatorService(new HacGroovyRunner(
                new CommerceProperties(),
                new UatProperties(),
                new UatCredentialResolver(new UatProperties()),
                null,
                null
        ), new HacFileOutputParser(), new ObjectMapper());
    }
}
