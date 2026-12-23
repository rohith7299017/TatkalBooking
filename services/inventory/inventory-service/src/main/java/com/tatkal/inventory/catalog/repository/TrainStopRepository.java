package com.tatkal.inventory.catalog.repository;

import com.tatkal.inventory.catalog.entity.TrainStop;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface TrainStopRepository extends JpaRepository<TrainStop, Long> {

    @Query("SELECT ts FROM TrainStop ts JOIN FETCH ts.station WHERE ts.train.id = :trainId ORDER BY ts.stopSeq")
    List<TrainStop> findByTrainIdOrderByStopSeq(@Param("trainId") Long trainId);

    Optional<TrainStop> findByTrainIdAndStopSeq(Long trainId, int stopSeq);

    void deleteByTrainId(Long trainId);

    @Query("""
            SELECT s1.train.id FROM TrainStop s1
            JOIN TrainStop s2 ON s1.train.id = s2.train.id
            WHERE s1.station.id = :fromStationId
              AND s2.station.id = :toStationId
              AND s1.stopSeq < s2.stopSeq
            """)
    List<Long> findTrainIdsServingSegment(@Param("fromStationId") Long fromStationId,
                                          @Param("toStationId") Long toStationId);
}
