package com.automationhub.apitesting;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HttpProxyServiceTest {

    private final HttpProxyService service = new HttpProxyService(RestClient.create());

    @Test
    void acceptsHttpsUrl() {
        assertEquals("atlas.example.com", service.validateUrl("https://atlas.example.com/v1/orders").getHost());
    }

    @Test
    void rejectsNonHttpSchemes() {
        assertThrows(IllegalArgumentException.class, () -> service.validateUrl("file:///etc/passwd"));
        assertThrows(IllegalArgumentException.class, () -> service.validateUrl("javascript:alert(1)"));
    }

    @Test
    void rejectsBlankHost() {
        assertThrows(IllegalArgumentException.class, () -> service.validateUrl("https:///no-host"));
        assertThrows(IllegalArgumentException.class, () -> service.validateUrl(""));
    }
}
