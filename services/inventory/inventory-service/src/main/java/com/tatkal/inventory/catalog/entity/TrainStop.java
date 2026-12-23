package com.tatkal.inventory.catalog.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "train_stops")
public class TrainStop {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "train_id", nullable = false)
    private Train train;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "station_id", nullable = false)
    private Station station;

    @Column(name = "stop_seq", nullable = false)
    private int stopSeq;

    @Column(name = "arrival_min", nullable = false)
    private int arrivalMin;

    @Column(name = "departure_min", nullable = false)
    private int departureMin;

    @Column(name = "distance_km", nullable = false)
    private int distanceKm;

    protected TrainStop() {
    }

    public TrainStop(Train train, Station station, int stopSeq, int arrivalMin, int departureMin, int distanceKm) {
        this.train = train;
        this.station = station;
        this.stopSeq = stopSeq;
        this.arrivalMin = arrivalMin;
        this.departureMin = departureMin;
        this.distanceKm = distanceKm;
    }

    public Long getId() {
        return id;
    }

    public Train getTrain() {
        return train;
    }

    public Station getStation() {
        return station;
    }

    public int getStopSeq() {
        return stopSeq;
    }

    public int getArrivalMin() {
        return arrivalMin;
    }

    public int getDepartureMin() {
        return departureMin;
    }

    public int getDistanceKm() {
        return distanceKm;
    }
}
