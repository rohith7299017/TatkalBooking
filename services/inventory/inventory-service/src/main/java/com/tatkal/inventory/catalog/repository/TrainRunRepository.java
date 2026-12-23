package com.tatkal.inventory.catalog.repository;

import com.tatkal.inventory.catalog.entity.TrainRun;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TrainRunRepository extends JpaRepository<TrainRun, Long> {

    Optional<TrainRun> findByTrainIdAndRunDate(Long trainId, LocalDate runDate);

    @Query("""
            SELECT r FROM TrainRun r
            JOIN FETCH r.train t
            WHERE t.id IN :trainIds AND t.active = true AND r.runDate = :runDate
            ORDER BY r.departureTime
            """)
    List<TrainRun> findActiveByTrainIdsAndDate(@Param("trainIds") List<Long> trainIds,
                                               @Param("runDate") LocalDate runDate);

    @Query("SELECT r FROM TrainRun r JOIN FETCH r.train WHERE r.id = :id")
    Optional<TrainRun> findByIdWithTrain(@Param("id") Long id);
}
