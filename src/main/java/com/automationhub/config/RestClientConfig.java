package com.automationhub.config;

import com.automationhub.commerce.CommerceProperties;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.net.http.HttpClient;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;

@Slf4j
@Configuration
@RequiredArgsConstructor
public class RestClientConfig {

    private final CommerceProperties commerceProperties;

    @Bean
    public RestClient.Builder restClientBuilder() {
        return RestClient.builder();
    }

    @Bean
    public RestClient occRestClient() {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(occHttpClient());
        factory.setReadTimeout(Duration.ofSeconds(60));
        return RestClient.builder()
                .requestFactory(factory)
                .defaultHeader("User-Agent",
                        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 "
                                + "(KHTML, like Gecko) Chrome/129.0.0.0 Safari/537.36")
                .defaultHeader("Accept", "application/json, text/plain, */*")
                .build();
    }

    private HttpClient occHttpClient() {
        try {
            SSLContext sslContext = SSLContext.getInstance("TLS");
            if (commerceProperties.getSsl() != null && commerceProperties.getSsl().isSkipVerify()) {
                log.warn("commerce.ssl.skip-verify=true — OCC client trusts api-sap-uat/dev/localhost certificates (JVM cacerts PKIX bypass)");
                System.setProperty("jdk.internal.httpclient.disableHostnameVerification", "true");
                sslContext.init(null, new TrustManager[]{trustAll()}, new SecureRandom());
            } else {
                sslContext.init(null, null, null);
            }
            return HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .sslContext(sslContext)
                    .connectTimeout(Duration.ofSeconds(30))
                    .build();
        } catch (Exception exception) {
            throw new IllegalStateException("OCC HttpClient SSL setup failed", exception);
        }
    }

    private static X509TrustManager trustAll() {
        return new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) {
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) {
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        };
    }
}
