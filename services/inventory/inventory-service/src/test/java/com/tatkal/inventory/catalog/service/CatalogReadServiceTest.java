package com.tatkal.inventory.catalog.service;

import com.tatkal.inventory.catalog.dto.CatalogDtos.FareQuoteResponse;
import com.tatkal.inventory.catalog.dto.CatalogDtos.TrainSearchResult;
import com.tatkal.inventory.catalog.entity.*;
import com.tatkal.inventory.catalog.repository.*;
import com.tatkal.inventory.common.config.CacheConfig;
import com.tatkal.inventory.common.exception.ApiException;
import com.tatkal.inventory.common.exception.ErrorCode;
import com.tatkal.inventory.inventory.service.InventoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

class CatalogReadServiceTest {

    private StationRepository stationRepository;
    private TrainStopRepository trainStopRepository;
    private TrainRunRepository trainRunRepository;
    private TatkalWindowRepository windowRepository;
    private ClassFareRepository classFareRepository;
    private CoachRepository coachRepository;
    private SeatRepository seatRepository;
    private InventoryService inventoryService;
    private CacheManager cacheManager;
    private CatalogReadService readService;

    private Station ndls;
    private Station bpl;
    private Train train;
    private TrainRun run;

    @BeforeEach
    void setUp() {
        stationRepository = mock(StationRepository.class);
        trainStopRepository = mock(TrainStopRepository.class);
        trainRunRepository = mock(TrainRunRepository.class);
        windowRepository = mock(TatkalWindowRepository.class);
        classFareRepository = mock(ClassFareRepository.class);
        coachRepository = mock(CoachRepository.class);
        seatRepository = mock(SeatRepository.class);
        inventoryService = mock(InventoryService.class);
        cacheManager = new ConcurrentMapCacheManager(
                CacheConfig.STATIONS_CACHE,
                CacheConfig.TRAIN_RUNS_CACHE,
                CacheConfig.FARES_CACHE,
                CacheConfig.TRAIN_SEARCH_CACHE,
                CacheConfig.AVAILABILITY_CACHE);

        readService = new CatalogReadService(
                stationRepository, trainStopRepository, trainRunRepository,
                windowRepository, classFareRepository, coachRepository,
                seatRepository, inventoryService, cacheManager);

        ndls = new Station("NDLS", "New Delhi", "New Delhi");
        ReflectionTestUtils.setField(ndls, "id", 1L);
        bpl = new Station("BPL", "Bhopal Junction", "Bhopal");
        ReflectionTestUtils.setField(bpl, "id", 2L);

        train = new Train("12301", "Rajdhani Express", true);
        ReflectionTestUtils.setField(train, "id", 10L);

        run = new TrainRun(train, LocalDate.of(2026, 12, 24), LocalTime.of(6, 0));
        ReflectionTestUtils.setField(run, "id", 100L);
    }

    @Test
    void secondIdenticalTrainSearchUsesCacheForStaticAndAvailability() {
        TrainStop s1 = new TrainStop(train, ndls, 1, 0, 0, 0);
        TrainStop s2 = new TrainStop(train, bpl, 2, 420, 430, 700);
        Coach coach = new Coach(train, "B1", "3A", 64);
        ClassFare fare = new ClassFare("3A", new BigDecimal("350.00"), new BigDecimal("1.15"), new BigDecimal("30.00"));
        TatkalWindow window = new TatkalWindow(run, "3A",
                Instant.parse("2026-12-23T04:30:00Z"),
                Instant.parse("2026-12-23T23:30:00Z"),
                10, WindowStatus.OPEN);

        when(stationRepository.findByCodeIgnoreCase("NDLS")).thenReturn(Optional.of(ndls));
        when(stationRepository.findByCodeIgnoreCase("BPL")).thenReturn(Optional.of(bpl));
        when(trainStopRepository.findTrainIdsServingSegment(1L, 2L)).thenReturn(List.of(10L));
        when(trainRunRepository.findActiveByTrainIdsAndDate(List.of(10L), LocalDate.of(2026, 12, 24)))
                .thenReturn(List.of(run));
        when(classFareRepository.findAll()).thenReturn(List.of(fare));
        when(trainStopRepository.findByTrainIdOrderByStopSeq(10L)).thenReturn(List.of(s1, s2));
        when(windowRepository.findByTrainRunIdOrderByClassCode(100L)).thenReturn(List.of(window));
        when(coachRepository.findByTrainIdOrderByCoachNo(10L)).thenReturn(List.of(coach));
        when(inventoryService.countAvailableSeats(100L, "3A", 1, 2)).thenReturn(58);

        List<TrainSearchResult> first = readService.searchTrains("NDLS", "BPL", LocalDate.of(2026, 12, 24));
        List<TrainSearchResult> second = readService.searchTrains("ndls", "bpl", LocalDate.of(2026, 12, 24));

        assertThat(first).hasSize(1);
        assertThat(first.getFirst().durationMinutes()).isEqualTo(420);
        assertThat(first.getFirst().departureTime()).isEqualTo("06:00");
        assertThat(first.getFirst().arrivalTime()).isEqualTo("13:00");
        assertThat(first.getFirst().classes()).hasSize(1);
        assertThat(first.getFirst().classes().getFirst().availableSeats()).isEqualTo(58);
        assertThat(first.getFirst().classes().getFirst().fare()).isEqualByComparingTo("1501.50");
        assertThat(second).isEqualTo(first);

        // Both static search and availability count were loaded exactly once.
        verify(trainRunRepository, times(1)).findActiveByTrainIdsAndDate(any(), any());
        verify(inventoryService, times(1)).countAvailableSeats(100L, "3A", 1, 2);
    }

    @Test
    void searchFallsBackToDbWhenCacheThrows() {
        CacheManager failingCacheManager = mock(CacheManager.class);
        Cache failingCache = mock(Cache.class);
        when(failingCacheManager.getCache(any())).thenReturn(failingCache);
        when(failingCache.get(any(), eq(List.class))).thenThrow(new RuntimeException("Redis down"));
        when(failingCache.get(any(), eq(Integer.class))).thenThrow(new RuntimeException("Redis down"));
        doThrow(new RuntimeException("Redis down")).when(failingCache).put(any(), any());

        CatalogReadService resilientService = new CatalogReadService(
                stationRepository, trainStopRepository, trainRunRepository,
                windowRepository, classFareRepository, coachRepository,
                seatRepository, inventoryService, failingCacheManager);

        TrainStop s1 = new TrainStop(train, ndls, 1, 0, 0, 0);
        TrainStop s2 = new TrainStop(train, bpl, 2, 420, 430, 700);
        when(stationRepository.findByCodeIgnoreCase("NDLS")).thenReturn(Optional.of(ndls));
        when(stationRepository.findByCodeIgnoreCase("BPL")).thenReturn(Optional.of(bpl));
        when(trainStopRepository.findTrainIdsServingSegment(1L, 2L)).thenReturn(List.of(10L));
        when(trainRunRepository.findActiveByTrainIdsAndDate(List.of(10L), LocalDate.of(2026, 12, 24)))
                .thenReturn(List.of(run));
        when(classFareRepository.findAll()).thenReturn(List.of());
        when(trainStopRepository.findByTrainIdOrderByStopSeq(10L)).thenReturn(List.of(s1, s2));
        when(windowRepository.findByTrainRunIdOrderByClassCode(100L)).thenReturn(List.of());
        when(coachRepository.findByTrainIdOrderByCoachNo(10L)).thenReturn(List.of());

        List<TrainSearchResult> results = resilientService.searchTrains("NDLS", "BPL", LocalDate.of(2026, 12, 24));
        assertThat(results).hasSize(1);
    }

    @Test
    void sameOriginAndDestinationReturnsInvalidSegment() {
        assertThatThrownBy(() -> readService.searchTrains("NDLS", "ndls", LocalDate.of(2026, 12, 24)))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_SEGMENT);
    }

    @Test
    void fareQuoteMatchesFormula() {
        TrainStop s1 = new TrainStop(train, ndls, 1, 0, 0, 0);
        TrainStop s2 = new TrainStop(train, bpl, 2, 420, 430, 700);
        ClassFare fare = new ClassFare("2A", new BigDecimal("550.00"), new BigDecimal("1.65"), new BigDecimal("30.00"));

        when(trainRunRepository.findByIdWithTrain(100L)).thenReturn(Optional.of(run));
        when(trainStopRepository.findByTrainIdAndStopSeq(10L, 1)).thenReturn(Optional.of(s1));
        when(trainStopRepository.findByTrainIdAndStopSeq(10L, 2)).thenReturn(Optional.of(s2));
        when(classFareRepository.findById("2A")).thenReturn(Optional.of(fare));

        FareQuoteResponse quote = readService.getFareQuote(100L, "2a", 1, 2);
        // base = 550 + 1.65*700 = 1705.00; tatkal = 511.50; total = 2216.50
        assertThat(quote.base()).isEqualByComparingTo("1705.00");
        assertThat(quote.tatkalCharge()).isEqualByComparingTo("511.50");
        assertThat(quote.total()).isEqualByComparingTo("2216.50");
        verify(inventoryService, never()).countAvailableSeats(any(), any(), anyInt(), anyInt());
    }
}
