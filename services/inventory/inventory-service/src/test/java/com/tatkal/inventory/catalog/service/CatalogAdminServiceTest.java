package com.tatkal.inventory.catalog.service;

import com.tatkal.inventory.catalog.dto.CatalogDtos.CoachRequest;
import com.tatkal.inventory.catalog.dto.CatalogDtos.StopRequest;
import com.tatkal.inventory.catalog.dto.CatalogDtos.TrainRequest;
import com.tatkal.inventory.catalog.dto.CatalogDtos.WindowRequest;
import com.tatkal.inventory.catalog.entity.Coach;
import com.tatkal.inventory.catalog.entity.Seat;
import com.tatkal.inventory.catalog.entity.Train;
import com.tatkal.inventory.catalog.entity.TrainRun;
import com.tatkal.inventory.catalog.repository.*;
import com.tatkal.inventory.common.exception.ApiException;
import com.tatkal.inventory.common.exception.ErrorCode;
import com.tatkal.inventory.inventory.service.InventoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CatalogAdminServiceTest {

    private TrainRepository trainRepository;
    private TrainRunRepository trainRunRepository;
    private CoachRepository coachRepository;
    private SeatRepository seatRepository;
    private CatalogAdminService adminService;

    @BeforeEach
    void setUp() {
        trainRepository = mock(TrainRepository.class);
        trainRunRepository = mock(TrainRunRepository.class);
        coachRepository = mock(CoachRepository.class);
        seatRepository = mock(SeatRepository.class);
        adminService = new CatalogAdminService(
                mock(StationRepository.class),
                trainRepository,
                mock(TrainStopRepository.class),
                trainRunRepository,
                mock(TatkalWindowRepository.class),
                mock(ClassFareRepository.class),
                coachRepository,
                seatRepository,
                mock(InventoryService.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void addCoachGeneratesExpectedSeats() {
        Train train = new Train("12301", "Rajdhani", true);
        ReflectionTestUtils.setField(train, "id", 1L);
        when(trainRepository.findById(1L)).thenReturn(Optional.of(train));
        when(coachRepository.existsByTrainIdAndCoachNo(1L, "A1")).thenReturn(false);
        when(coachRepository.save(any(Coach.class))).thenAnswer(inv -> {
            Coach c = inv.getArgument(0);
            ReflectionTestUtils.setField(c, "id", 5L);
            return c;
        });

        var response = adminService.addCoach(1L, new CoachRequest("a1", "2a", 46));

        assertThat(response.coachNo()).isEqualTo("A1");
        assertThat(response.classCode()).isEqualTo("2A");
        assertThat(response.seatCount()).isEqualTo(46);

        ArgumentCaptor<List<Seat>> seatsCaptor = ArgumentCaptor.forClass(List.class);
        verify(seatRepository).saveAll(seatsCaptor.capture());
        assertThat(seatsCaptor.getValue()).hasSize(46);
        assertThat(seatsCaptor.getValue().getFirst().getSeatNo()).isEqualTo(1);
        assertThat(seatsCaptor.getValue().getLast().getSeatNo()).isEqualTo(46);
    }

    @Test
    void createTrainRejectsNonContiguousStops() {
        when(trainRepository.existsByNumber("99999")).thenReturn(false);
        TrainRequest bad = new TrainRequest("99999", "Bad Train", true, List.of(
                new StopRequest(1L, 1, 0, 0, 0),
                new StopRequest(2L, 3, 100, 105, 150)));

        assertThatThrownBy(() -> adminService.createTrain(bad))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void createWindowRejectsClosesAtBeforeOpensAt() {
        Train train = new Train("12301", "Rajdhani", true);
        TrainRun run = new TrainRun(train, LocalDate.of(2026, 12, 24), LocalTime.of(6, 0));
        when(trainRunRepository.findById(10L)).thenReturn(Optional.of(run));

        Instant now = Instant.parse("2026-12-23T05:00:00Z");
        WindowRequest bad = new WindowRequest("3A", now, now, 10);

        assertThatThrownBy(() -> adminService.createOrUpdateWindow(10L, bad))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
