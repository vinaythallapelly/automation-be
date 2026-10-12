package com.automationhub.service;

import com.automationhub.dto.HttpProxyRequest;
import com.automationhub.dto.HttpProxyResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.URI;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class HttpProxyService {

    private final RestClient occRestClient;

    public URI validateUrl(String raw) {
        if (!StringUtils.hasText(raw)) {
            throw new IllegalArgumentException("URL is required");
        }
        URI uri;
        try {
            uri = URI.create(raw.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Invalid URL");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"https".equals(scheme) && !"http".equals(scheme)) {
            throw new IllegalArgumentException("Only http/https URLs are allowed");
        }
        if (!StringUtils.hasText(uri.getHost())) {
            throw new IllegalArgumentException("URL host is required");
        }
        return uri;
    }

    public HttpProxyResponse execute(HttpProxyRequest request) {
        URI uri = validateUrl(request.getUrl());
        HttpMethod method = parseMethod(request.getMethod());
        String body = request.getBody();
        boolean sendBody = StringUtils.hasText(body)
                && method != HttpMethod.GET
                && method != HttpMethod.HEAD;

        RestClient.RequestBodySpec spec = occRestClient.method(method).uri(uri);
        Map<String, String> headers = request.getHeaders();
        if (headers != null) {
            headers.forEach((key, value) -> {
                if (StringUtils.hasText(key) && value != null) {
                    spec.header(key, value);
                }
            });
        }

        try {
            ResponseEntity<String> response = sendBody
                    ? spec.contentType(contentType(headers)).body(body).retrieve().toEntity(String.class)
                    : spec.retrieve().toEntity(String.class);
            return new HttpProxyResponse(
                    response.getStatusCode().value(),
                    response.getBody() == null ? "" : response.getBody(),
                    null
            );
        } catch (RestClientResponseException exception) {
            return new HttpProxyResponse(
                    exception.getStatusCode().value(),
                    exception.getResponseBodyAsString(),
                    null
            );
        } catch (RestClientException exception) {
            log.warn("HTTP proxy failed {} {}: {}", method, uri, exception.getMessage());
            return new HttpProxyResponse(502, "", String.valueOf(exception.getMessage()));
        }
    }

    private static HttpMethod parseMethod(String raw) {
        String value = StringUtils.hasText(raw) ? raw.trim().toUpperCase(Locale.ROOT) : "GET";
        try {
            return HttpMethod.valueOf(value);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Unsupported HTTP method: " + value);
        }
    }

    private static MediaType contentType(Map<String, String> headers) {
        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if ("content-type".equalsIgnoreCase(entry.getKey()) && StringUtils.hasText(entry.getValue())) {
                    try {
                        return MediaType.parseMediaType(entry.getValue());
                    } catch (Exception ignored) {
                        break;
                    }
                }
            }
        }
        return MediaType.APPLICATION_JSON;
    }
}
