package com.tatkal.inventory.common.config;

import com.tatkal.inventory.catalog.dto.CatalogDtos.*;
import com.tatkal.inventory.catalog.entity.WindowStatus;
import com.tatkal.inventory.catalog.service.CatalogReadService.StaticClassInfo;
import com.tatkal.inventory.catalog.service.CatalogReadService.StaticTrainSearchEntry;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.serializer.RedisSerializer;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RedisSerializationTest {

    @Test
    void roundTripsStationList() {
        RedisSerializer<List<StationResponse>> serializer = CacheConfig.typedListJsonSerializer(StationResponse.class);
        List<StationResponse> stations = List.of(
                new StationResponse(1L, "NDLS", "New Delhi", "New Delhi"),
                new StationResponse(2L, "BPL", "Bhopal Junction", "Bhopal"));

        byte[] bytes = serializer.serialize(stations);
        List<StationResponse> restored = serializer.deserialize(bytes);

        assertThat(restored).isEqualTo(stations);
    }

    @Test
    void roundTripsTrainRunDetail() {
        RedisSerializer<TrainRunDetailResponse> serializer = CacheConfig.typedJsonSerializer(TrainRunDetailResponse.class);
        TrainRunDetailResponse detail = new TrainRunDetailResponse(
                100L, 10L, "12301", "Rajdhani Express",
                LocalDate.of(2026, 12, 24), LocalTime.of(6, 0),
                List.of(new StopResponse(1, 1L, "NDLS", "New Delhi", "New Delhi", 0, 0, 0)),
                List.of(new WindowResponse(5L, 100L, "3A", WindowStatus.OPEN,
                        Instant.parse("2026-12-23T04:30:00Z"),
                        Instant.parse("2026-12-24T00:00:00Z"), 10)));

        byte[] bytes = serializer.serialize(detail);
        TrainRunDetailResponse restored = serializer.deserialize(bytes);

        assertThat(restored).isEqualTo(detail);
    }

    @Test
    void roundTripsFareQuoteAndInteger() {
        RedisSerializer<FareQuoteResponse> fareSerializer = CacheConfig.typedJsonSerializer(FareQuoteResponse.class);
        RedisSerializer<Integer> intSerializer = CacheConfig.typedJsonSerializer(Integer.class);

        FareQuoteResponse fare = new FareQuoteResponse(
                new BigDecimal("1155.00"), new BigDecimal("346.50"), new BigDecimal("1501.50"), "INR");
        assertThat(fareSerializer.deserialize(fareSerializer.serialize(fare))).isEqualTo(fare);
        assertThat(intSerializer.deserialize(intSerializer.serialize(42))).isEqualTo(42);
    }

    @Test
    void roundTripsStaticTrainSearchEntries() {
        RedisSerializer<List<StaticTrainSearchEntry>> serializer =
                CacheConfig.typedListJsonSerializer(StaticTrainSearchEntry.class);
        List<StaticTrainSearchEntry> entries = List.of(new StaticTrainSearchEntry(
                100L, "12301", "Rajdhani Express",
                LocalDate.of(2026, 12, 24), 1, 4, "06:00", "13:00", 420,
                List.of(new StaticClassInfo("3A", new BigDecimal("1501.50"),
                        new WindowSummary(WindowStatus.OPEN,
                                Instant.parse("2026-12-23T04:30:00Z"),
                                Instant.parse("2026-12-24T00:00:00Z"))))));

        byte[] bytes = serializer.serialize(entries);
        List<StaticTrainSearchEntry> restored = serializer.deserialize(bytes);

        assertThat(restored).isEqualTo(entries);
    }
}
