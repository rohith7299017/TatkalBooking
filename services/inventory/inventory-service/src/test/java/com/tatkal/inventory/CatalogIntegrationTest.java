package com.tatkal.inventory;

import com.redis.testcontainers.RedisContainer;
import com.tatkal.inventory.common.config.CacheConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Full-stack M1-M3 acceptance test against real MySQL 8.4 and Redis 7 containers.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Testcontainers(disabledWithoutDocker = true)
class CatalogIntegrationTest {

    private static final String INTERNAL_KEY = "integration-test-internal-key";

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
        registry.add("app.internal-api-key", () -> INTERNAL_KEY);
        registry.add("app.admission-token-secret", () -> "integration-test-secret-at-least-32-bytes-long");
        registry.add("app.scheduling.enabled", () -> "false");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private StringRedisTemplate redisTemplate;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void m1M2M3AcceptanceChecksPass() throws Exception {
        // M1: health is UP
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        // M1: /internal/** without API key returns 401
        mockMvc.perform(get("/internal/catalog/windows")
                        .param("trainRunId", "1")
                        .param("classCode", "3A"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED_INTERNAL"));

        // M2: demo seeding requires ADMIN role
        mockMvc.perform(post("/api/catalog/admin/demo-data/seed")
                        .header("X-User-Id", "2")
                        .header("X-User-Roles", "USER"))
                .andExpect(status().isForbidden());

        // M2: seed demo dataset (6 stations, 3 trains, 21 runs, 63 windows)
        MvcResult seedResult = mockMvc.perform(post("/api/catalog/admin/demo-data/seed")
                        .header("X-User-Id", "1")
                        .header("X-User-Roles", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stations").value(6))
                .andExpect(jsonPath("$.trains").value(3))
                .andExpect(jsonPath("$.runs").value(21))
                .andExpect(jsonPath("$.windows").value(63))
                .andReturn();
        JsonNode seedJson = jsonMapper.readTree(seedResult.getResponse().getContentAsString());
        assertThat(seedJson.get("inventoryRows").asInt()).isGreaterThan(0);

        // M2: re-seeding is idempotent (0 new inventory rows inserted)
        mockMvc.perform(post("/api/catalog/admin/demo-data/seed")
                        .header("X-User-Id", "1")
                        .header("X-User-Roles", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inventoryRows").value(0));

        // M3: station search
        mockMvc.perform(get("/api/catalog/stations").param("q", "NDL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("NDLS"));

        // M3: train search caches static data (10 min) and availability (10 sec) in Redis
        String searchDate = LocalDate.now(ZoneId.of("Asia/Kolkata")).plusDays(2).toString();
        String firstBody = mockMvc.perform(get("/api/catalog/trains/search")
                        .param("from", "NDLS")
                        .param("to", "BPL")
                        .param("date", searchDate))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andReturn()
                .getResponse()
                .getContentAsString();

        String secondBody = mockMvc.perform(get("/api/catalog/trains/search")
                        .param("from", "NDLS")
                        .param("to", "BPL")
                        .param("date", searchDate))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(secondBody).isEqualTo(firstBody);

        String staticCacheKey = CacheConfig.TRAIN_SEARCH_CACHE + "::NDLS:BPL:" + searchDate;
        Long staticTtl = redisTemplate.getExpire(staticCacheKey, TimeUnit.SECONDS);
        assertThat(staticTtl).isNotNull().isGreaterThan(60L);

        JsonNode runs = jsonMapper.readTree(firstBody);
        long firstRunId = runs.get(0).get("trainRunId").asLong();
        int fromSeq = runs.get(0).get("fromStopSeq").asInt();
        int toSeq = runs.get(0).get("toStopSeq").asInt();

        String availCacheKey = CacheConfig.AVAILABILITY_CACHE + "::" + firstRunId + ":3A:" + fromSeq + ":" + toSeq;
        Long availTtl = redisTemplate.getExpire(availCacheKey, TimeUnit.SECONDS);
        assertThat(availTtl).isNotNull().isBetween(1L, 10L);

        // M3: fare matches hand-checked formula for NDLS -> BPL (700 km) in 3A
        mockMvc.perform(get("/internal/catalog/fare")
                        .param("trainRunId", String.valueOf(firstRunId))
                        .param("classCode", "3A")
                        .param("fromStop", String.valueOf(fromSeq))
                        .param("toStop", String.valueOf(toSeq))
                        .header("X-Internal-Api-Key", INTERNAL_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.base").value(1155.00))
                .andExpect(jsonPath("$.tatkalCharge").value(346.50))
                .andExpect(jsonPath("$.total").value(1501.50))
                .andExpect(jsonPath("$.currency").value("INR"));

        // M3: run details & seatmap
        mockMvc.perform(get("/api/catalog/train-runs/" + firstRunId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stops.length()").value(6))
                .andExpect(jsonPath("$.windows.length()").value(3));

        mockMvc.perform(get("/api/catalog/train-runs/" + firstRunId + "/seatmap")
                        .param("classCode", "3A")
                        .param("fromStop", String.valueOf(fromSeq))
                        .param("toStop", String.valueOf(toSeq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coaches.length()").value(2));
    }
}
