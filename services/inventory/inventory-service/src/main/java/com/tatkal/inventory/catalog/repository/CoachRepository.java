package com.tatkal.inventory.catalog.repository;

import com.tatkal.inventory.catalog.entity.Coach;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CoachRepository extends JpaRepository<Coach, Long> {

    List<Coach> findByTrainIdOrderByCoachNo(Long trainId);

    List<Coach> findByTrainIdAndClassCodeOrderByCoachNo(Long trainId, String classCode);

    boolean existsByTrainIdAndCoachNo(Long trainId, String coachNo);
}
