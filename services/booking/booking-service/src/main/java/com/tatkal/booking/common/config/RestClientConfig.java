package com.tatkal.booking.common.config;

import java.net.http.HttpClient;

import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.tatkal.booking.booking.client.InventoryProperties;
import com.tatkal.booking.common.filter.CorrelationIdFilter;

/**
 * Configures the RestClient used for internal calls to inventory-service.
 * Strict timeouts (1s connect / 2s read) prevent slow inventory responses from
 * exhausting threads; calls must always execute outside open DB transactions.
 */
@Configuration
public class RestClientConfig {

    public static final String INTERNAL_API_KEY_HEADER = "X-Internal-Api-Key";

    @Bean
    public RestClient inventoryRestClient(InventoryProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .build();

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.readTimeout());

        return RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .requestInterceptor(outboundHeadersInterceptor(properties.internalApiKey()))
                .build();
    }

    static ClientHttpRequestInterceptor outboundHeadersInterceptor(String internalApiKey) {
        return (request, body, execution) -> {
            if (internalApiKey != null && !internalApiKey.isBlank()) {
                request.getHeaders().set(INTERNAL_API_KEY_HEADER, internalApiKey);
            }
            // Propagate correlation ID so traces stay linked across service boundaries.
            String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
            if (correlationId != null && !correlationId.isBlank()) {
                request.getHeaders().set(CorrelationIdFilter.HEADER_NAME, correlationId);
            }
            return execution.execute(request, body);
        };
    }
}
