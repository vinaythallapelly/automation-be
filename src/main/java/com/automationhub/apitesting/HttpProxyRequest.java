package com.automationhub.apitesting;

import lombok.Getter;
import lombok.Setter;

import java.util.Map;

@Getter
@Setter
public class HttpProxyRequest {
    private String url;
    private String method = "GET";
    private Map<String, String> headers;
    private String body;
}
