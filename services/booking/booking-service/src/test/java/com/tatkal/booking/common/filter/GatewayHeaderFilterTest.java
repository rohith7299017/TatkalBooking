package com.tatkal.booking.common.filter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.tatkal.booking.common.security.AuthenticatedUser;
import com.tatkal.booking.common.security.UserContext;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class GatewayHeaderFilterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final GatewayHeaderFilter filter = new GatewayHeaderFilter(objectMapper);

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void rejectsApiRequestMissingUserIdHeaderWithStandardErrorJson() throws Exception {
        MDC.put(CorrelationIdFilter.MDC_KEY, "corr-missing-user");
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/bookings");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

        assertThat(chainCalled.get()).isFalse();
        assertThat(response.getStatus()).isEqualTo(403);
        JsonNode json = objectMapper.readTree(response.getContentAsByteArray());
        assertThat(json.get("status").asInt()).isEqualTo(403);
        assertThat(json.get("code").asString()).isEqualTo("FORBIDDEN");
        assertThat(json.get("path").asString()).isEqualTo("/api/bookings");
        assertThat(json.get("correlationId").asString()).isEqualTo("corr-missing-user");
        assertThat(json.get("details").isArray()).isTrue();
    }

    @Test
    void attachesAuthenticatedUserForValidApiRequest() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/bookings/1");
        request.addHeader(GatewayHeaderFilter.USER_ID_HEADER, "42");
        request.addHeader(GatewayHeaderFilter.USER_ROLES_HEADER, "passenger, admin");
        request.addHeader(GatewayHeaderFilter.USER_EMAIL_HEADER, "alice@example.com");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> {
            chainCalled.set(true);
            AuthenticatedUser user = UserContext.requireUser((MockHttpServletRequest) req);
            assertThat(user.userId()).isEqualTo("42");
            assertThat(user.roles()).containsExactlyInAnyOrder("PASSENGER", "ADMIN");
            assertThat(user.email()).isEqualTo("alice@example.com");
            assertThat(user.isAdmin()).isTrue();
        });

        assertThat(chainCalled.get()).isTrue();
    }

    @Test
    void rejectsNonAdminOnBookingAndPaymentAdminRoutes() throws Exception {
        for (String path : new String[] {
                "/api/bookings/admin/stats",
                "/api/payments/admin/mock-config"
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
            request.addHeader(GatewayHeaderFilter.USER_ID_HEADER, "7");
            request.addHeader(GatewayHeaderFilter.USER_ROLES_HEADER, "PASSENGER");
            MockHttpServletResponse response = new MockHttpServletResponse();
            AtomicBoolean chainCalled = new AtomicBoolean(false);

            filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

            assertThat(chainCalled.get()).isFalse();
            assertThat(response.getStatus()).isEqualTo(403);
        }
    }

    @Test
    void allowsAdminOnAdminRoutes() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/bookings/admin/stats");
        request.addHeader(GatewayHeaderFilter.USER_ID_HEADER, "1");
        request.addHeader(GatewayHeaderFilter.USER_ROLES_HEADER, "ADMIN");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

        assertThat(chainCalled.get()).isTrue();
    }

    @Test
    void skipsWebhookAndActuatorEndpoints() throws Exception {
        for (String path : new String[] {
                "/internal/payments/webhook",
                "/actuator/health"
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
            MockHttpServletResponse response = new MockHttpServletResponse();
            AtomicBoolean chainCalled = new AtomicBoolean(false);

            filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

            assertThat(chainCalled.get()).isTrue();
        }
    }
}
