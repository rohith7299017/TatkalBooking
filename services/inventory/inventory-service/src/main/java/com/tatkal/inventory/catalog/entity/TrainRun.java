package com.tatkal.inventory.catalog.entity;

import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.LocalTime;

@Entity
@Table(name = "train_runs")
public class TrainRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "train_id", nullable = false)
    private Train train;

    @Column(name = "run_date", nullable = false)
    private LocalDate runDate;

    @Column(name = "departure_time", nullable = false)
    private LocalTime departureTime;

    protected TrainRun() {
    }

    public TrainRun(Train train, LocalDate runDate, LocalTime departureTime) {
        this.train = train;
        this.runDate = runDate;
        this.departureTime = departureTime;
    }

    public Long getId() {
        return id;
    }

    public Train getTrain() {
        return train;
    }

    public LocalDate getRunDate() {
        return runDate;
    }

    public LocalTime getDepartureTime() {
        return departureTime;
    }
}
