package com.tatkal.inventory.catalog.repository;

import com.tatkal.inventory.catalog.entity.TatkalWindow;
import com.tatkal.inventory.catalog.entity.WindowStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface TatkalWindowRepository extends JpaRepository<TatkalWindow, Long> {

    List<TatkalWindow> findByTrainRunIdOrderByClassCode(Long trainRunId);

    Optional<TatkalWindow> findByTrainRunIdAndClassCode(Long trainRunId, String classCode);

    List<TatkalWindow> findByStatus(WindowStatus status);

    @Modifying
    @Query("""
            UPDATE TatkalWindow w SET w.status = 'OPEN'
            WHERE w.status = 'SCHEDULED' AND w.opensAt <= :now AND w.closesAt > :now
            """)
    int openDueWindows(@Param("now") Instant now);

    @Modifying
    @Query("""
            UPDATE TatkalWindow w SET w.status = 'CLOSED'
            WHERE w.status IN ('SCHEDULED', 'OPEN') AND w.closesAt <= :now
            """)
    int closeExpiredWindows(@Param("now") Instant now);
}
