package com.tatkal.inventory.catalog.repository;

import com.tatkal.inventory.catalog.entity.Seat;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface SeatRepository extends JpaRepository<Seat, Long> {

    @Query("SELECT s FROM Seat s JOIN FETCH s.coach c WHERE c.train.id = :trainId ORDER BY c.coachNo, s.seatNo")
    List<Seat> findByTrainIdWithCoach(@Param("trainId") Long trainId);

    @Query("SELECT s FROM Seat s JOIN FETCH s.coach c WHERE c.train.id = :trainId AND c.classCode = :classCode ORDER BY c.coachNo, s.seatNo")
    List<Seat> findByTrainIdAndClassCodeWithCoach(@Param("trainId") Long trainId, @Param("classCode") String classCode);
}
