package com.tatkal.inventory.catalog.service;

import com.tatkal.inventory.catalog.dto.CatalogDtos.*;
import com.tatkal.inventory.catalog.entity.*;
import com.tatkal.inventory.catalog.repository.*;
import com.tatkal.inventory.common.exception.ApiException;
import com.tatkal.inventory.common.exception.ErrorCode;
import com.tatkal.inventory.inventory.service.InventoryDtos;
import com.tatkal.inventory.inventory.service.InventoryService;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Service
public class CatalogAdminService {

    private static final String[] BERTH_PATTERN_SL = {"LB", "MB", "UB", "LB", "MB", "UB", "SL", "SU"};
    private static final String[] BERTH_PATTERN_2A = {"LB", "UB", "LB", "UB", "SL", "SU"};

    private final StationRepository stationRepository;
    private final TrainRepository trainRepository;
    private final TrainStopRepository trainStopRepository;
    private final TrainRunRepository trainRunRepository;
    private final TatkalWindowRepository windowRepository;
    private final ClassFareRepository classFareRepository;
    private final CoachRepository coachRepository;
    private final SeatRepository seatRepository;
    private final InventoryService inventoryService;

    public CatalogAdminService(StationRepository stationRepository,
                               TrainRepository trainRepository,
                               TrainStopRepository trainStopRepository,
                               TrainRunRepository trainRunRepository,
                               TatkalWindowRepository windowRepository,
                               ClassFareRepository classFareRepository,
                               CoachRepository coachRepository,
                               SeatRepository seatRepository,
                               InventoryService inventoryService) {
        this.stationRepository = stationRepository;
        this.trainRepository = trainRepository;
        this.trainStopRepository = trainStopRepository;
        this.trainRunRepository = trainRunRepository;
        this.windowRepository = windowRepository;
        this.classFareRepository = classFareRepository;
        this.coachRepository = coachRepository;
        this.seatRepository = seatRepository;
        this.inventoryService = inventoryService;
    }

    @Transactional
    @CacheEvict(value = {"stations", "trainSearch"}, allEntries = true)
    public StationResponse createStation(StationRequest req) {
        String code = normalizeCode(req.code());
        if (stationRepository.existsByCodeIgnoreCase(code)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Station code already exists: " + code);
        }
        Station saved = stationRepository.save(new Station(code, req.name().trim(), req.city().trim()));
        return toStationResponse(saved);
    }

    @Transactional
    @CacheEvict(value = {"stations", "trainSearch", "trainRuns"}, allEntries = true)
    public StationResponse updateStation(Long id, StationRequest req) {
        Station station = stationRepository.findById(id)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Station not found"));
        String code = normalizeCode(req.code());
        if (!station.getCode().equalsIgnoreCase(code) && stationRepository.existsByCodeIgnoreCase(code)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Station code already exists: " + code);
        }
        station.setCode(code);
        station.setName(req.name().trim());
        station.setCity(req.city().trim());
        return toStationResponse(stationRepository.save(station));
    }

    @Transactional
    @CacheEvict(value = {"stations", "trainSearch", "trainRuns"}, allEntries = true)
    public void deleteStation(Long id) {
        if (!stationRepository.existsById(id)) {
            throw new ApiException(ErrorCode.NOT_FOUND, "Station not found");
        }
        stationRepository.deleteById(id);
    }

    @Transactional
    @CacheEvict(value = {"trainSearch", "trainRuns"}, allEntries = true)
    public TrainResponse createTrain(TrainRequest req) {
        String number = req.number().trim();
        if (trainRepository.existsByNumber(number)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Train number already exists: " + number);
        }
        validateStops(req.stops());
        Train train = trainRepository.save(new Train(number, req.name().trim(), req.active() == null || req.active()));
        List<TrainStop> stops = saveStops(train, req.stops());
        return toTrainResponse(train, stops);
    }

    @Transactional
    @CacheEvict(value = {"trainSearch", "trainRuns"}, allEntries = true)
    public TrainResponse updateTrain(Long id, TrainRequest req) {
        Train train = trainRepository.findById(id)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Train not found"));
        validateStops(req.stops());
        train.setNumber(req.number().trim());
        train.setName(req.name().trim());
        if (req.active() != null) {
            train.setActive(req.active());
        }
        trainStopRepository.deleteByTrainId(train.getId());
        trainStopRepository.flush();
        List<TrainStop> stops = saveStops(train, req.stops());
        return toTrainResponse(train, stops);
    }

    @Transactional
    @CacheEvict(value = {"trainSearch", "availability"}, allEntries = true)
    public CoachResponse addCoach(Long trainId, CoachRequest req) {
        Train train = trainRepository.findById(trainId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Train not found"));
        String coachNo = normalizeCode(req.coachNo());
        String classCode = normalizeCode(req.classCode());
        if (coachRepository.existsByTrainIdAndCoachNo(trainId, coachNo)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Coach already exists on train: " + coachNo);
        }
        Coach coach = coachRepository.save(new Coach(train, coachNo, classCode, req.seatCount()));
        createSeatsForCoach(coach, req.seatCount(), classCode);
        return new CoachResponse(coach.getId(), trainId, coach.getCoachNo(), coach.getClassCode(), coach.getSeatCount());
    }

    @Transactional
    @CacheEvict(value = {"trainSearch", "trainRuns"}, allEntries = true)
    public TrainRunDetailResponse createTrainRun(TrainRunRequest req) {
        Train train = trainRepository.findById(req.trainId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Train not found"));
        if (trainRunRepository.findByTrainIdAndRunDate(train.getId(), req.runDate()).isPresent()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Train run already exists for this date");
        }
        LocalTime departure = req.departureTime() != null ? req.departureTime() : LocalTime.of(6, 0);
        TrainRun run = trainRunRepository.save(new TrainRun(train, req.runDate(), departure));
        List<StopResponse> stops = trainStopRepository.findByTrainIdOrderByStopSeq(train.getId())
                .stream().map(CatalogAdminService::toStopResponse).toList();
        return new TrainRunDetailResponse(run.getId(), train.getId(), train.getNumber(), train.getName(),
                run.getRunDate(), run.getDepartureTime(), stops, List.of());
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "trainSearch", allEntries = true),
            @CacheEvict(value = "trainRuns", allEntries = true)
    })
    public WindowResponse createOrUpdateWindow(Long trainRunId, WindowRequest req) {
        TrainRun run = trainRunRepository.findById(trainRunId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Train run not found"));
        if (!req.closesAt().isAfter(req.opensAt())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "closesAt must be after opensAt");
        }
        String classCode = normalizeCode(req.classCode());
        TatkalWindow window = windowRepository.findByTrainRunIdAndClassCode(trainRunId, classCode)
                .map(existing -> {
                    existing.setOpensAt(req.opensAt());
                    existing.setClosesAt(req.closesAt());
                    existing.setAdmitRatePerSec(req.admitRatePerSec());
                    return existing;
                })
                .orElseGet(() -> new TatkalWindow(run, classCode, req.opensAt(), req.closesAt(),
                        req.admitRatePerSec(), WindowStatus.SCHEDULED));
        return toWindowResponse(windowRepository.save(window));
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "trainSearch", allEntries = true),
            @CacheEvict(value = "trainRuns", allEntries = true)
    })
    public WindowResponse openWindowNow(Long windowId) {
        TatkalWindow window = windowRepository.findById(windowId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Window not found"));
        window.setStatus(WindowStatus.OPEN);
        return toWindowResponse(windowRepository.save(window));
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "trainSearch", allEntries = true),
            @CacheEvict(value = "trainRuns", allEntries = true)
    })
    public WindowResponse closeWindowNow(Long windowId) {
        TatkalWindow window = windowRepository.findById(windowId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Window not found"));
        window.setStatus(WindowStatus.CLOSED);
        return toWindowResponse(windowRepository.save(window));
    }

    @Transactional
    @CacheEvict(value = {"trainSearch", "fares"}, allEntries = true)
    public ClassFareResponse upsertClassFare(String classCode, ClassFareRequest req) {
        String code = normalizeCode(classCode);
        ClassFare fare = classFareRepository.findById(code)
                .map(existing -> {
                    existing.setBaseFare(req.baseFare());
                    existing.setPerKm(req.perKm());
                    existing.setTatkalPct(req.tatkalPct());
                    return existing;
                })
                .orElseGet(() -> new ClassFare(code, req.baseFare(), req.perKm(), req.tatkalPct()));
        ClassFare saved = classFareRepository.save(fare);
        return new ClassFareResponse(saved.getClassCode(), saved.getBaseFare(), saved.getPerKm(), saved.getTatkalPct());
    }

    @Transactional
    @CacheEvict(value = {"availability", "trainSearch"}, allEntries = true)
    public GenerateInventoryResponse generateInventoryForRun(Long trainRunId) {
        TrainRun run = trainRunRepository.findByIdWithTrain(trainRunId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Train run not found"));
        List<TrainStop> stops = trainStopRepository.findByTrainIdOrderByStopSeq(run.getTrain().getId());
        if (stops.size() < 2) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Train must have at least 2 stops to generate inventory");
        }
        int maxStopSeq = stops.getLast().getStopSeq();
        List<InventoryDtos.SeatGenerationSpec> seatSpecs = seatRepository.findByTrainIdWithCoach(run.getTrain().getId())
                .stream()
                .map(s -> new InventoryDtos.SeatGenerationSpec(s.getId(), s.getCoach().getClassCode()))
                .toList();
        int inserted = inventoryService.generateInventory(trainRunId, seatSpecs, maxStopSeq);
        return new GenerateInventoryResponse(trainRunId, inserted);
    }

    void createSeatsForCoach(Coach coach, int seatCount, String classCode) {
        String[] pattern = "2A".equalsIgnoreCase(classCode) ? BERTH_PATTERN_2A : BERTH_PATTERN_SL;
        List<Seat> seats = new ArrayList<>(seatCount);
        for (int i = 1; i <= seatCount; i++) {
            String berthType = pattern[(i - 1) % pattern.length];
            seats.add(new Seat(coach, i, berthType));
        }
        seatRepository.saveAll(seats);
    }

    private void validateStops(List<StopRequest> stops) {
        List<StopRequest> sorted = stops.stream()
                .sorted(Comparator.comparingInt(StopRequest::stopSeq))
                .toList();
        if (sorted.size() < 2) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "A train must have at least 2 stops");
        }
        for (int i = 0; i < sorted.size(); i++) {
            StopRequest stop = sorted.get(i);
            if (stop.stopSeq() != i + 1) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "Stop sequences must be contiguous starting from 1");
            }
            if (i > 0 && stop.distanceKm() <= sorted.get(i - 1).distanceKm()) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "Stop distances must strictly increase");
            }
        }
    }

    private List<TrainStop> saveStops(Train train, List<StopRequest> stopRequests) {
        List<TrainStop> result = new ArrayList<>(stopRequests.size());
        for (StopRequest sr : stopRequests) {
            Station station = stationRepository.findById(sr.stationId())
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Station not found: " + sr.stationId()));
            result.add(new TrainStop(train, station, sr.stopSeq(), sr.arrivalMin(), sr.departureMin(), sr.distanceKm()));
        }
        return trainStopRepository.saveAll(result);
    }

    static String normalizeCode(String raw) {
        return raw.trim().toUpperCase(Locale.ROOT);
    }

    static StationResponse toStationResponse(Station s) {
        return new StationResponse(s.getId(), s.getCode(), s.getName(), s.getCity());
    }

    static StopResponse toStopResponse(TrainStop ts) {
        Station s = ts.getStation();
        return new StopResponse(ts.getStopSeq(), s.getId(), s.getCode(), s.getName(), s.getCity(),
                ts.getArrivalMin(), ts.getDepartureMin(), ts.getDistanceKm());
    }

    static TrainResponse toTrainResponse(Train t, List<TrainStop> stops) {
        return new TrainResponse(t.getId(), t.getNumber(), t.getName(), t.isActive(),
                stops.stream().sorted(Comparator.comparingInt(TrainStop::getStopSeq))
                        .map(CatalogAdminService::toStopResponse).toList());
    }

    static WindowResponse toWindowResponse(TatkalWindow w) {
        return new WindowResponse(w.getId(), w.getTrainRun().getId(), w.getClassCode(),
                w.getStatus(), w.getOpensAt(), w.getClosesAt(), w.getAdmitRatePerSec());
    }
}
