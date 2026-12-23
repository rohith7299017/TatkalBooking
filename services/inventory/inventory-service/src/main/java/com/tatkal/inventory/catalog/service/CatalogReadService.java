package com.tatkal.inventory.catalog.service;

import com.tatkal.inventory.catalog.dto.CatalogDtos.*;
import com.tatkal.inventory.catalog.entity.*;
import com.tatkal.inventory.catalog.repository.*;
import com.tatkal.inventory.common.config.CacheConfig;
import com.tatkal.inventory.common.exception.ApiException;
import com.tatkal.inventory.common.exception.ErrorCode;
import com.tatkal.inventory.inventory.service.InventoryService;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class CatalogReadService implements CatalogWindowService {

    private static final int MAX_STATION_RESULTS = 20;

    private final StationRepository stationRepository;
    private final TrainStopRepository trainStopRepository;
    private final TrainRunRepository trainRunRepository;
    private final TatkalWindowRepository windowRepository;
    private final ClassFareRepository classFareRepository;
    private final CoachRepository coachRepository;
    private final SeatRepository seatRepository;
    private final InventoryService inventoryService;
    private final CacheManager cacheManager;

    public CatalogReadService(StationRepository stationRepository,
                              TrainStopRepository trainStopRepository,
                              TrainRunRepository trainRunRepository,
                              TatkalWindowRepository windowRepository,
                              ClassFareRepository classFareRepository,
                              CoachRepository coachRepository,
                              SeatRepository seatRepository,
                              InventoryService inventoryService,
                              CacheManager cacheManager) {
        this.stationRepository = stationRepository;
        this.trainStopRepository = trainStopRepository;
        this.trainRunRepository = trainRunRepository;
        this.windowRepository = windowRepository;
        this.classFareRepository = classFareRepository;
        this.coachRepository = coachRepository;
        this.seatRepository = seatRepository;
        this.inventoryService = inventoryService;
        this.cacheManager = cacheManager;
    }

    @Transactional(readOnly = true)
    @Cacheable(value = CacheConfig.STATIONS_CACHE, key = "#query == null ? '' : #query.trim().toLowerCase()")
    public List<StationResponse> searchStations(String query) {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) {
            return stationRepository.findAll(PageRequest.of(0, MAX_STATION_RESULTS)).stream()
                    .map(CatalogAdminService::toStationResponse)
                    .toList();
        }
        return stationRepository.search(q, PageRequest.of(0, MAX_STATION_RESULTS)).stream()
                .map(CatalogAdminService::toStationResponse)
                .toList();
    }

    /**
     * Searches train runs between two stations on a given date.
     * Static schedule + fare details are cached in Redis for 10 minutes;
     * seat availability counts are cached separately in Redis for 10 seconds.
     */
    @Transactional(readOnly = true)
    public List<TrainSearchResult> searchTrains(String fromCode, String toCode, LocalDate date) {
        String from = CatalogAdminService.normalizeCode(fromCode);
        String to = CatalogAdminService.normalizeCode(toCode);
        if (from.equals(to)) {
            throw new ApiException(ErrorCode.INVALID_SEGMENT, "Origin and destination stations must be different");
        }

        List<StaticTrainSearchEntry> staticEntries = getOrLoadStaticSearch(from, to, date);
        if (staticEntries.isEmpty()) {
            return List.of();
        }

        List<TrainSearchResult> results = new ArrayList<>(staticEntries.size());
        for (StaticTrainSearchEntry entry : staticEntries) {
            List<ClassAvailability> classes = entry.classes().stream()
                    .map(c -> new ClassAvailability(
                            c.classCode(),
                            getCachedAvailableSeats(entry.trainRunId(), c.classCode(),
                                    entry.fromStopSeq(), entry.toStopSeq()),
                            c.fare(),
                            c.window()))
                    .toList();
            results.add(new TrainSearchResult(
                    entry.trainRunId(),
                    entry.trainNumber(),
                    entry.trainName(),
                    entry.runDate(),
                    entry.fromStopSeq(),
                    entry.toStopSeq(),
                    entry.departureTime(),
                    entry.arrivalTime(),
                    entry.durationMinutes(),
                    classes));
        }
        return results;
    }

    @Transactional(readOnly = true)
    @Cacheable(value = CacheConfig.TRAIN_RUNS_CACHE, key = "#trainRunId")
    public TrainRunDetailResponse getTrainRun(Long trainRunId) {
        TrainRun run = trainRunRepository.findByIdWithTrain(trainRunId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Train run not found"));
        Train train = run.getTrain();
        List<StopResponse> stops = trainStopRepository.findByTrainIdOrderByStopSeq(train.getId())
                .stream().map(CatalogAdminService::toStopResponse).toList();
        List<WindowResponse> windows = windowRepository.findByTrainRunIdOrderByClassCode(trainRunId)
                .stream().map(CatalogAdminService::toWindowResponse).toList();
        return new TrainRunDetailResponse(run.getId(), train.getId(), train.getNumber(), train.getName(),
                run.getRunDate(), run.getDepartureTime(), stops, windows);
    }

    @Transactional(readOnly = true)
    public SeatMapResponse getSeatMap(Long trainRunId, String classCode, int fromStopSeq, int toStopSeq) {
        String normalizedClass = CatalogAdminService.normalizeCode(classCode);
        TrainRun run = trainRunRepository.findByIdWithTrain(trainRunId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Train run not found"));
        validateSegment(run.getTrain().getId(), fromStopSeq, toStopSeq);

        Set<Long> availableSeatIds = inventoryService.findAvailableSeatIds(
                trainRunId, normalizedClass, fromStopSeq, toStopSeq);
        List<Seat> seats = seatRepository.findByTrainIdAndClassCodeWithCoach(run.getTrain().getId(), normalizedClass);

        Map<String, List<SeatStatusResponse>> byCoach = new LinkedHashMap<>();
        for (Seat seat : seats) {
            String coachNo = seat.getCoach().getCoachNo();
            byCoach.computeIfAbsent(coachNo, k -> new ArrayList<>())
                    .add(new SeatStatusResponse(
                            seat.getId(),
                            seat.getSeatNo(),
                            seat.getBerthType(),
                            availableSeatIds.contains(seat.getId())));
        }

        List<CoachSeatMapResponse> coaches = byCoach.entrySet().stream()
                .map(e -> new CoachSeatMapResponse(e.getKey(), normalizedClass, e.getValue()))
                .toList();
        return new SeatMapResponse(trainRunId, normalizedClass, fromStopSeq, toStopSeq, coaches);
    }

    @Transactional(readOnly = true)
    @Cacheable(value = CacheConfig.FARES_CACHE,
            key = "#trainRunId + ':' + #classCode.trim().toUpperCase() + ':' + #fromStopSeq + ':' + #toStopSeq")
    public FareQuoteResponse getFareQuote(Long trainRunId, String classCode, int fromStopSeq, int toStopSeq) {
        String normalizedClass = CatalogAdminService.normalizeCode(classCode);
        TrainRun run = trainRunRepository.findByIdWithTrain(trainRunId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Train run not found"));
        TrainStop[] segment = validateSegment(run.getTrain().getId(), fromStopSeq, toStopSeq);
        ClassFare fare = classFareRepository.findById(normalizedClass)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Fare not configured for class: " + normalizedClass));
        return FareCalculator.calculate(fare, segment[0].getDistanceKm(), segment[1].getDistanceKm());
    }

    @Override
    @Transactional(readOnly = true)
    public WindowInfo getWindow(Long trainRunId, String classCode) {
        String normalizedClass = CatalogAdminService.normalizeCode(classCode);
        TatkalWindow w = windowRepository.findByTrainRunIdAndClassCode(trainRunId, normalizedClass)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Tatkal window not found"));
        return toWindowInfo(w);
    }

    @Transactional(readOnly = true)
    public WindowSummary getWindowSummary(Long trainRunId, String classCode) {
        WindowInfo info = getWindow(trainRunId, classCode);
        return new WindowSummary(info.status(), info.opensAt(), info.closesAt());
    }

    @Override
    @Transactional(readOnly = true)
    public List<WindowInfo> getOpenWindows() {
        return windowRepository.findByStatus(WindowStatus.OPEN).stream()
                .map(CatalogReadService::toWindowInfo)
                .toList();
    }

    @Override
    @Transactional
    public int transitionDueWindows(Instant now) {
        int closed = windowRepository.closeExpiredWindows(now);
        int opened = windowRepository.openDueWindows(now);
        if (closed > 0 || opened > 0) {
            clearCache(CacheConfig.TRAIN_SEARCH_CACHE);
            clearCache(CacheConfig.TRAIN_RUNS_CACHE);
        }
        return closed + opened;
    }

    @SuppressWarnings("unchecked")
    private List<StaticTrainSearchEntry> getOrLoadStaticSearch(String from, String to, LocalDate date) {
        String key = from + ":" + to + ":" + date;
        Cache cache = cacheManager.getCache(CacheConfig.TRAIN_SEARCH_CACHE);
        if (cache != null) {
            try {
                List<StaticTrainSearchEntry> cached = cache.get(key, List.class);
                if (cached != null) {
                    return cached;
                }
            } catch (RuntimeException ex) {
                // Already logged gracefully by CacheErrorHandler; fall through to DB.
            }
        }
        List<StaticTrainSearchEntry> loaded = loadStaticSearchFromDb(from, to, date);
        if (cache != null) {
            try {
                cache.put(key, loaded);
            } catch (RuntimeException ex) {
                // Degrade gracefully when Redis is unavailable.
            }
        }
        return loaded;
    }

    private int getCachedAvailableSeats(Long trainRunId, String classCode, int fromStopSeq, int toStopSeq) {
        String key = trainRunId + ":" + classCode + ":" + fromStopSeq + ":" + toStopSeq;
        Cache cache = cacheManager.getCache(CacheConfig.AVAILABILITY_CACHE);
        if (cache != null) {
            try {
                Integer cached = cache.get(key, Integer.class);
                if (cached != null) {
                    return cached;
                }
            } catch (RuntimeException ex) {
                // Fall back to DB.
            }
        }
        int count = inventoryService.countAvailableSeats(trainRunId, classCode, fromStopSeq, toStopSeq);
        if (cache != null) {
            try {
                cache.put(key, count);
            } catch (RuntimeException ex) {
                // Ignore Redis put error.
            }
        }
        return count;
    }

    private List<StaticTrainSearchEntry> loadStaticSearchFromDb(String from, String to, LocalDate date) {
        Station fromStation = stationRepository.findByCodeIgnoreCase(from)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Origin station not found: " + from));
        Station toStation = stationRepository.findByCodeIgnoreCase(to)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Destination station not found: " + to));

        List<Long> trainIds = trainStopRepository.findTrainIdsServingSegment(fromStation.getId(), toStation.getId());
        if (trainIds.isEmpty()) {
            return List.of();
        }

        List<TrainRun> runs = trainRunRepository.findActiveByTrainIdsAndDate(trainIds, date);
        if (runs.isEmpty()) {
            return List.of();
        }

        Map<String, ClassFare> fares = classFareRepository.findAll().stream()
                .collect(Collectors.toMap(ClassFare::getClassCode, f -> f));

        List<StaticTrainSearchEntry> entries = new ArrayList<>(runs.size());
        for (TrainRun run : runs) {
            Train train = run.getTrain();
            List<TrainStop> stops = trainStopRepository.findByTrainIdOrderByStopSeq(train.getId());
            TrainStop fromStop = stops.stream()
                    .filter(s -> s.getStation().getId().equals(fromStation.getId()))
                    .findFirst().orElse(null);
            TrainStop toStop = stops.stream()
                    .filter(s -> s.getStation().getId().equals(toStation.getId()))
                    .findFirst().orElse(null);
            if (fromStop == null || toStop == null || fromStop.getStopSeq() >= toStop.getStopSeq()) {
                continue;
            }

            int durationMinutes = toStop.getArrivalMin() - fromStop.getDepartureMin();
            LocalTime depTime = run.getDepartureTime().plusMinutes(fromStop.getDepartureMin());
            LocalTime arrTime = run.getDepartureTime().plusMinutes(toStop.getArrivalMin());

            Map<String, TatkalWindow> windowsByClass = windowRepository.findByTrainRunIdOrderByClassCode(run.getId())
                    .stream().collect(Collectors.toMap(TatkalWindow::getClassCode, w -> w));

            List<String> classCodes = coachRepository.findByTrainIdOrderByCoachNo(train.getId()).stream()
                    .map(Coach::getClassCode)
                    .distinct()
                    .sorted()
                    .toList();

            List<StaticClassInfo> classInfos = new ArrayList<>(classCodes.size());
            for (String classCode : classCodes) {
                ClassFare fare = fares.get(classCode);
                if (fare == null) {
                    continue;
                }
                FareQuoteResponse quote = FareCalculator.calculate(fare, fromStop.getDistanceKm(), toStop.getDistanceKm());
                TatkalWindow window = windowsByClass.get(classCode);
                WindowSummary windowSummary = window == null
                        ? null
                        : new WindowSummary(window.getStatus(), window.getOpensAt(), window.getClosesAt());
                classInfos.add(new StaticClassInfo(classCode, quote.total(), windowSummary));
            }

            entries.add(new StaticTrainSearchEntry(
                    run.getId(),
                    train.getNumber(),
                    train.getName(),
                    run.getRunDate(),
                    fromStop.getStopSeq(),
                    toStop.getStopSeq(),
                    depTime.toString(),
                    arrTime.toString(),
                    durationMinutes,
                    classInfos));
        }
        return entries;
    }

    private TrainStop[] validateSegment(Long trainId, int fromStopSeq, int toStopSeq) {
        if (fromStopSeq < 1 || toStopSeq <= fromStopSeq) {
            throw new ApiException(ErrorCode.INVALID_SEGMENT, "fromStop must be less than toStop and >= 1");
        }
        TrainStop from = trainStopRepository.findByTrainIdAndStopSeq(trainId, fromStopSeq)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_SEGMENT, "Invalid origin stop sequence: " + fromStopSeq));
        TrainStop to = trainStopRepository.findByTrainIdAndStopSeq(trainId, toStopSeq)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_SEGMENT, "Invalid destination stop sequence: " + toStopSeq));
        return new TrainStop[]{from, to};
    }

    private void clearCache(String name) {
        Cache cache = cacheManager.getCache(name);
        if (cache != null) {
            try {
                cache.clear();
            } catch (RuntimeException ex) {
                // Ignored when Redis is down.
            }
        }
    }

    private static WindowInfo toWindowInfo(TatkalWindow w) {
        return new WindowInfo(w.getId(), w.getTrainRun().getId(), w.getClassCode(),
                w.getStatus(), w.getOpensAt(), w.getClosesAt(), w.getAdmitRatePerSec());
    }

    public record StaticClassInfo(String classCode, java.math.BigDecimal fare, WindowSummary window) {
    }

    public record StaticTrainSearchEntry(
            Long trainRunId,
            String trainNumber,
            String trainName,
            LocalDate runDate,
            int fromStopSeq,
            int toStopSeq,
            String departureTime,
            String arrivalTime,
            int durationMinutes,
            List<StaticClassInfo> classes) {
    }
}
