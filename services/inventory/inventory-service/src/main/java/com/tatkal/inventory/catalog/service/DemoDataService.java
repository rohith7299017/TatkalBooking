package com.tatkal.inventory.catalog.service;

import com.tatkal.inventory.catalog.dto.CatalogDtos.DemoSeedResponse;
import com.tatkal.inventory.catalog.entity.*;
import com.tatkal.inventory.catalog.repository.*;
import com.tatkal.inventory.inventory.service.InventoryDtos;
import com.tatkal.inventory.inventory.service.InventoryService;
import com.tatkal.inventory.waitingroom.service.WaitingRoomService;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.*;
import java.util.List;
import java.util.Map;

@Service
@Profile("dev")
public class DemoDataService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final Map<String, Integer> CLASS_SEAT_COUNTS = Map.of(
            "SL", 72,
            "3A", 64,
            "2A", 46);

    private final StationRepository stationRepository;
    private final TrainRepository trainRepository;
    private final TrainStopRepository trainStopRepository;
    private final TrainRunRepository trainRunRepository;
    private final TatkalWindowRepository windowRepository;
    private final ClassFareRepository classFareRepository;
    private final CoachRepository coachRepository;
    private final SeatRepository seatRepository;
    private final CatalogAdminService adminService;
    private final InventoryService inventoryService;
    private final WaitingRoomService waitingRoomService;
    private final CacheManager cacheManager;
    private final Clock clock;

    public DemoDataService(StationRepository stationRepository,
                           TrainRepository trainRepository,
                           TrainStopRepository trainStopRepository,
                           TrainRunRepository trainRunRepository,
                           TatkalWindowRepository windowRepository,
                           ClassFareRepository classFareRepository,
                           CoachRepository coachRepository,
                           SeatRepository seatRepository,
                           CatalogAdminService adminService,
                           InventoryService inventoryService,
                           WaitingRoomService waitingRoomService,
                           CacheManager cacheManager,
                           Clock clock) {
        this.stationRepository = stationRepository;
        this.trainRepository = trainRepository;
        this.trainStopRepository = trainStopRepository;
        this.trainRunRepository = trainRunRepository;
        this.windowRepository = windowRepository;
        this.classFareRepository = classFareRepository;
        this.coachRepository = coachRepository;
        this.seatRepository = seatRepository;
        this.adminService = adminService;
        this.inventoryService = inventoryService;
        this.waitingRoomService = waitingRoomService;
        this.cacheManager = cacheManager;
        this.clock = clock;
    }

    /**
     * Seeds 6 stations, 3 trains, 2 coaches per class (SL/3A/2A), runs for the next 7 days,
     * Tatkal windows (AC at 10:00 IST, non-AC at 11:00 IST the day before), and seat_inventory.
     * Safe to call multiple times (idempotent).
     */
    @Transactional
    public DemoSeedResponse seed() {
        seedFares();
        List<Station> stations = seedStations();

        List<TrainSpec> trainSpecs = List.of(
                new TrainSpec("12301", "Rajdhani Express", LocalTime.of(6, 0)),
                new TrainSpec("12951", "Superfast Express", LocalTime.of(9, 30)),
                new TrainSpec("12627", "Karnataka Express", LocalTime.of(16, 15)));

        int runsCreatedOrFound = 0;
        int windowsCreatedOrFound = 0;
        int inventoryInserted = 0;

        LocalDate today = LocalDate.now(clock.withZone(IST));

        for (TrainSpec spec : trainSpecs) {
            Train train = seedTrain(spec, stations);
            seedCoaches(train);
            List<InventoryDtos.SeatGenerationSpec> seatSpecs = seatRepository.findByTrainIdWithCoach(train.getId())
                    .stream()
                    .map(s -> new InventoryDtos.SeatGenerationSpec(s.getId(), s.getCoach().getClassCode()))
                    .toList();

            for (int day = 1; day <= 7; day++) {
                LocalDate runDate = today.plusDays(day);
                TrainRun run = trainRunRepository.findByTrainIdAndRunDate(train.getId(), runDate)
                        .orElseGet(() -> trainRunRepository.save(new TrainRun(train, runDate, spec.departureTime())));
                runsCreatedOrFound++;

                for (String classCode : List.of("SL", "3A", "2A")) {
                    LocalDate openDate = runDate.minusDays(1);
                    LocalTime openTime = "SL".equals(classCode) ? LocalTime.of(11, 0) : LocalTime.of(10, 0);
                    Instant opensAt = openDate.atTime(openTime).atZone(IST).toInstant();
                    Instant closesAt = runDate.atTime(spec.departureTime()).atZone(IST).toInstant().minusSeconds(3600);
                    if (!closesAt.isAfter(opensAt)) {
                        closesAt = opensAt.plus(Duration.ofHours(6));
                    }
                    final Instant finalOpens = opensAt;
                    final Instant finalCloses = closesAt;
                    WindowStatus initialStatus = resolveInitialStatus(finalOpens, finalCloses);
                    windowRepository.findByTrainRunIdAndClassCode(run.getId(), classCode)
                            .orElseGet(() -> windowRepository.save(
                                    new TatkalWindow(run, classCode, finalOpens, finalCloses, 10, initialStatus)));
                    windowsCreatedOrFound++;
                }

                inventoryInserted += inventoryService.generateInventory(run.getId(), seatSpecs, stations.size());
            }
        }

        evictAllCaches();
        return new DemoSeedResponse(stations.size(), trainSpecs.size(), runsCreatedOrFound,
                windowsCreatedOrFound, inventoryInserted);
    }

    @Transactional
    public void reset() {
        inventoryService.resetAllInventory();
        waitingRoomService.clearAllKeys();
        evictAllCaches();
    }

    private WindowStatus resolveInitialStatus(Instant opensAt, Instant closesAt) {
        Instant now = clock.instant();
        if (!now.isBefore(closesAt)) {
            return WindowStatus.CLOSED;
        }
        if (!now.isBefore(opensAt)) {
            return WindowStatus.OPEN;
        }
        return WindowStatus.SCHEDULED;
    }

    private void seedFares() {
        upsertFare("SL", "120.00", "0.45", "30.00");
        upsertFare("3A", "350.00", "1.15", "30.00");
        upsertFare("2A", "550.00", "1.65", "30.00");
    }

    private void upsertFare(String code, String base, String perKm, String pct) {
        if (!classFareRepository.existsById(code)) {
            classFareRepository.save(new ClassFare(code, new BigDecimal(base), new BigDecimal(perKm), new BigDecimal(pct)));
        }
    }

    private List<Station> seedStations() {
        record StationSpec(String code, String name, String city) {
        }
        List<StationSpec> specs = List.of(
                new StationSpec("NDLS", "New Delhi", "New Delhi"),
                new StationSpec("AGC", "Agra Cantt", "Agra"),
                new StationSpec("GWL", "Gwalior Junction", "Gwalior"),
                new StationSpec("BPL", "Bhopal Junction", "Bhopal"),
                new StationSpec("NGP", "Nagpur Junction", "Nagpur"),
                new StationSpec("HYB", "Hyderabad Deccan", "Hyderabad"));
        return specs.stream()
                .map(s -> stationRepository.findByCodeIgnoreCase(s.code())
                        .orElseGet(() -> stationRepository.save(new Station(s.code(), s.name(), s.city()))))
                .toList();
    }

    private Train seedTrain(TrainSpec spec, List<Station> stations) {
        Train existing = trainRepository.findByNumber(spec.number()).orElse(null);
        if (existing != null) {
            return existing;
        }
        Train train = trainRepository.save(new Train(spec.number(), spec.name(), true));
        int[] arrivalMins = {0, 120, 210, 420, 660, 960};
        int[] departureMins = {0, 125, 215, 430, 670, 960};
        int[] distancesKm = {0, 195, 315, 700, 1090, 1660};
        for (int i = 0; i < stations.size(); i++) {
            trainStopRepository.save(new TrainStop(
                    train, stations.get(i), i + 1, arrivalMins[i], departureMins[i], distancesKm[i]));
        }
        return train;
    }

    private void seedCoaches(Train train) {
        for (String classCode : List.of("SL", "3A", "2A")) {
            int seatCount = CLASS_SEAT_COUNTS.get(classCode);
            for (int c = 1; c <= 2; c++) {
                String coachNo = switch (classCode) {
                    case "SL" -> "S" + c;
                    case "3A" -> "B" + c;
                    case "2A" -> "A" + c;
                    default -> classCode + c;
                };
                if (!coachRepository.existsByTrainIdAndCoachNo(train.getId(), coachNo)) {
                    Coach coach = coachRepository.save(new Coach(train, coachNo, classCode, seatCount));
                    adminService.createSeatsForCoach(coach, seatCount, classCode);
                }
            }
        }
    }

    private void evictAllCaches() {
        for (String name : cacheManager.getCacheNames()) {
            Cache cache = cacheManager.getCache(name);
            if (cache != null) {
                cache.clear();
            }
        }
    }

    private record TrainSpec(String number, String name, LocalTime departureTime) {
    }
}
