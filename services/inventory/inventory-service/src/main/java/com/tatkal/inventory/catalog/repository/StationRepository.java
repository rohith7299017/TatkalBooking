package com.tatkal.inventory.catalog.repository;

import com.tatkal.inventory.catalog.entity.Station;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface StationRepository extends JpaRepository<Station, Long> {

    Optional<Station> findByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCase(String code);

    @Query("""
            SELECT s FROM Station s
            WHERE LOWER(s.code) LIKE LOWER(CONCAT(:q, '%'))
               OR LOWER(s.name) LIKE LOWER(CONCAT('%', :q, '%'))
               OR LOWER(s.city) LIKE LOWER(CONCAT('%', :q, '%'))
            ORDER BY CASE WHEN LOWER(s.code) = LOWER(:q) THEN 0 ELSE 1 END, s.code
            """)
    List<Station> search(@Param("q") String q, Pageable pageable);
}
