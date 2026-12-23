package com.tatkal.inventory.catalog.service;

import com.tatkal.inventory.catalog.entity.TrainRun;
import com.tatkal.inventory.catalog.repository.TrainRunRepository;
import com.tatkal.inventory.catalog.repository.TrainStopRepository;
import com.tatkal.inventory.common.exception.ApiException;
import com.tatkal.inventory.common.exception.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Standalone segment validator so inventory can depend on CatalogSegmentService
 * without creating a circular dependency with CatalogReadService -> InventoryService.
 */
@Service
public class DefaultCatalogSegmentService implements CatalogSegmentService {

    private final TrainRunRepository trainRunRepository;
    private final TrainStopRepository trainStopRepository;

    public DefaultCatalogSegmentService(TrainRunRepository trainRunRepository,
                                        TrainStopRepository trainStopRepository) {
        this.trainRunRepository = trainRunRepository;
        this.trainStopRepository = trainStopRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public void validateRunSegment(Long trainRunId, int fromStopSeq, int toStopSeq) {
        TrainRun run = trainRunRepository.findByIdWithTrain(trainRunId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Train run not found"));
        if (fromStopSeq < 1 || toStopSeq <= fromStopSeq) {
            throw new ApiException(ErrorCode.INVALID_SEGMENT, "fromStop must be less than toStop and >= 1");
        }
        Long trainId = run.getTrain().getId();
        trainStopRepository.findByTrainIdAndStopSeq(trainId, fromStopSeq)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_SEGMENT, "Invalid origin stop sequence: " + fromStopSeq));
        trainStopRepository.findByTrainIdAndStopSeq(trainId, toStopSeq)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_SEGMENT, "Invalid destination stop sequence: " + toStopSeq));
    }
}
