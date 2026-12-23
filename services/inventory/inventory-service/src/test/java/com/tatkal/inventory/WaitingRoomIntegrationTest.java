package com.tatkal.inventory;

import com.redis.testcontainers.RedisContainer;
import com.tatkal.inventory.waitingroom.service.RedisWaitingRoomService;
import com.tatkal.inventory.waitingroom.service.WaitingRoomService;
import com.tatkal.inventory.waitingroom.token.AdmissionTokenService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * M8-M9 waiting room and Prometheus integration test against real MySQL 8.4 + Redis 7.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Testcontainers(disabledWithoutDocker = true)
class WaitingRoomIntegrationTest {

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer(DockerImageName.parse("mysql:8.4"))
            .withDatabaseName("inventory_db")
            .withUsername("tatkal_test")
            .withPassword("tatkal_test");

    @Container
    static final RedisContainer REDIS = new RedisContainer(DockerImageName.parse("redis:7"));

    @DynamicPropertySource
    static void overrideProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> MYSQL.getJdbcUrl() + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC");
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", REDIS::getFirstMappedPort);
        registry.add("app.internal-api-key", () -> "integration-test-internal-key");
        registry.add("app.admission-token-secret", () -> "integration-test-secret-at-least-32-bytes-long");
        registry.add("app.scheduling.enabled", () -> "false");
        registry.add("management.prometheus.metrics.export.enabled", () -> "true");
    }

    @Autowired
    private RedisWaitingRoomService waitingRoomService;

    @Autowired
    private AdmissionTokenService tokenService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void enforcesFcfsOrderingIdempotentJoinAtomicAdmissionAndPrometheusMetrics() throws Exception {
        waitingRoomService.clearAllKeys();
        long runId = setupOpenWindow("91001", "3A", 2);

        // Users join in strict order u1, u2, u3
        var j1 = waitingRoomService.join("u1", runId, "3A");
        var j2 = waitingRoomService.join("u2", runId, "3A");
        var j3 = waitingRoomService.join("u3", runId, "3A");
        assertThat(j1.position()).isEqualTo(1L);
        assertThat(j2.position()).isEqualTo(2L);
        assertThat(j3.position()).isEqualTo(3L);

        // Joining twice preserves original queue position
        assertThat(waitingRoomService.join("u2", runId, "3A").position()).isEqualTo(2L);

        // Admit rate = 2: admits u1 and u2 atomically, leaves u3 at position 1
        assertThat(waitingRoomService.admitNextBatch(runId, "3A", 2)).isEqualTo(2);

        var s1 = waitingRoomService.status("u1", runId, "3A");
        var s2 = waitingRoomService.status("u2", runId, "3A");
        var s3 = waitingRoomService.status("u3", runId, "3A");

        assertThat(s1.state()).isEqualTo(WaitingRoomService.QueueState.ADMITTED);
        assertThat(s2.state()).isEqualTo(WaitingRoomService.QueueState.ADMITTED);
        assertThat(s3.state()).isEqualTo(WaitingRoomService.QueueState.WAITING);
        assertThat(s3.position()).isEqualTo(1L);

        // Verify valid token claims and reject tampered token
        var claims = tokenService.verify(s1.admissionToken());
        assertThat(claims.userId()).isEqualTo("u1");
        assertThat(claims.trainRunId()).isEqualTo(runId);
        assertThat(claims.classCode()).isEqualTo("3A");
        assertThatThrownBy(() -> tokenService.verify(s1.admissionToken() + "x"))
                .isInstanceOf(IllegalArgumentException.class);

        // M9: Prometheus endpoint exposes waiting room metrics
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("waitingroom_joins_total")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("waitingroom_admitted_total")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("waitingroom_queue_length")));
    }

    private long setupOpenWindow(String trainNumber, String classCode, int admitRate) {
        jdbcTemplate.update("INSERT INTO trains (number, name, active) VALUES (?, 'Queue Test Train', true)", trainNumber);
        long trainId = jdbcTemplate.queryForObject("SELECT id FROM trains WHERE number = ?", Long.class, trainNumber);
        jdbcTemplate.update("INSERT INTO train_runs (train_id, run_date, departure_time) VALUES (?, '2027-01-11', '09:00:00')", trainId);
        long runId = jdbcTemplate.queryForObject("SELECT id FROM train_runs WHERE train_id = ?", Long.class, trainId);
        jdbcTemplate.update("""
                INSERT INTO tatkal_windows (train_run_id, class_code, opens_at, closes_at, admit_rate_per_sec, status)
                VALUES (?, ?, DATE_ADD(NOW(), INTERVAL -1 HOUR), DATE_ADD(NOW(), INTERVAL 2 HOUR), ?, 'OPEN')
                """, runId, classCode, admitRate);
        return runId;
    }
}
