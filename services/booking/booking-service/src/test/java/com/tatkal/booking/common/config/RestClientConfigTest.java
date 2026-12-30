package com.tatkal.booking.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.web.client.RestClient;

import com.tatkal.booking.booking.client.InventoryProperties;
import com.tatkal.booking.common.filter.CorrelationIdFilter;

class RestClientConfigTest {

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void outboundInterceptorAddsInternalApiKeyAndCorrelationId() throws Exception {
        MDC.put(CorrelationIdFilter.MDC_KEY, "corr-outbound-99");
        ClientHttpRequestInterceptor interceptor =
                RestClientConfig.outboundHeadersInterceptor("secret-key-123");
        MockClientHttpRequest request =
                new MockClientHttpRequest(HttpMethod.GET, URI.create("http://inventory/internal/catalog/window"));
        ClientHttpRequestExecution execution =
                (req, body) -> new MockClientHttpResponse(new byte[0], HttpStatus.OK);

        interceptor.intercept(request, new byte[0], execution);

        assertThat(request.getHeaders().getFirst(RestClientConfig.INTERNAL_API_KEY_HEADER))
                .isEqualTo("secret-key-123");
        assertThat(request.getHeaders().getFirst(CorrelationIdFilter.HEADER_NAME))
                .isEqualTo("corr-outbound-99");
    }

    @Test
    void buildsInventoryRestClientWithConfiguredDefaults() {
        InventoryProperties props = new InventoryProperties(
                "http://localhost:8082", "test-key", null, null);
        RestClientConfig config = new RestClientConfig();

        RestClient client = config.inventoryRestClient(props);

        assertThat(client).isNotNull();
        assertThat(props.connectTimeout()).isEqualTo(Duration.ofSeconds(1));
        assertThat(props.readTimeout()).isEqualTo(Duration.ofSeconds(2));
    }
}
