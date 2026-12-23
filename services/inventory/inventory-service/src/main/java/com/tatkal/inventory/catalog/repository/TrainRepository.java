package com.tatkal.inventory.catalog.repository;

import com.tatkal.inventory.catalog.entity.Train;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface TrainRepository extends JpaRepository<Train, Long> {
    Optional<Train> findByNumber(String number);
    boolean existsByNumber(String number);
}
