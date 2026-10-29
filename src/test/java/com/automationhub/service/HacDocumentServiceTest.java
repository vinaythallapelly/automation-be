package com.automationhub.service;

import com.automationhub.config.CommerceProperties;
import com.automationhub.config.UatCredentialResolver;
import com.automationhub.config.UatProperties;
import com.automationhub.dto.HacDocumentRequest;
import com.automationhub.dto.HacFilePayload;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HacDocumentServiceTest {

    @Test
    void previewMapsOrderAndKindsIntoGroovy() {
        HacDocumentService service = service();
        HacDocumentRequest request = new HacDocumentRequest();
        request.setEnv("local");
        request.setOrderCode("C2609222004");
        request.setDocuments(List.of("RECEIPT_A", "DO_SLIP", "ACK_SLIP"));
        String script = service.preview(request).getScript();
        assertTrue(script.contains("@Field String ORDER_CODE = \"C2609222004\""));
        assertTrue(script.contains("\"RECEIPT_A\""));
        assertTrue(script.contains("\"DO_SLIP\""));
        assertTrue(script.contains("\"ACK_SLIP\""));
        assertTrue(script.contains("@Field String ENV_FOLDER = \"local\""));
        assertTrue(script.contains("orderPrefix"));
        assertTrue(script.contains("MMMM"));
        assertFalse(script.contains("__ORDER_CODE__"));
        assertFalse(script.contains("__DOCUMENTS__"));
        assertFalse(script.contains("__ENV_FOLDER__"));
        assertFalse(script.contains("SEARCH_DAYS"));
    }

    @Test
    void envFolderFollowsHubEnv() {
        HacDocumentService service = service();
        assertEquals("local", service.envFolderFor("local"));
        assertEquals("local", service.envFolderFor("sit"));
        assertEquals("dev", service.envFolderFor("dev"));
        assertEquals("uat", service.envFolderFor("uat"));
        assertEquals("uat", service.envFolderFor("uat2"));
        assertEquals("prod", service.envFolderFor("prod"));
    }

    @Test
    void orderCodeRequired() {
        HacDocumentService service = service();
        assertThrows(IllegalArgumentException.class, () -> service.preview(new HacDocumentRequest()));
    }

    @Test
    void parserReadsReceiptS3Block() {
        HacFileOutputParser parser = new HacFileOutputParser();
        List<HacFilePayload> files = parser.parse("""
                RECEIPT_A: s3://docs/OrderReceiptA-C2609222004.pdf
                ###BEGIN_FILE### kind=RECEIPT_A name=OrderReceiptA-C2609222004.pdf s3=s3://docs/OrderReceiptA-C2609222004.pdf truncated=false bytes=40
                url=https://cdn.example/a.pdf
                source=S3 prefix OrderReceiptA-C2609222004
                ###END_FILE###
                """);
        assertEquals(1, files.size());
        assertEquals("RECEIPT_A", files.get(0).getKind());
        assertEquals("s3://docs/OrderReceiptA-C2609222004.pdf", files.get(0).getS3());
        assertTrue(files.get(0).getContent().contains("https://cdn.example/a.pdf"));
    }

    private HacDocumentService service() {
        return new HacDocumentService(new HacGroovyRunner(
                new CommerceProperties(),
                new UatProperties(),
                new UatCredentialResolver(new UatProperties()),
                null,
                null
        ), new HacFileOutputParser());
    }
}
