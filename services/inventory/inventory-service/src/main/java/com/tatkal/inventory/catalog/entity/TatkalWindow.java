package com.tatkal.inventory.catalog.entity;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "tatkal_windows")
public class TatkalWindow {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "train_run_id", nullable = false)
    private TrainRun trainRun;

    @Column(name = "class_code", nullable = false, length = 8)
    private String classCode;

    @Column(name = "opens_at", nullable = false)
    private Instant opensAt;

    @Column(name = "closes_at", nullable = false)
    private Instant closesAt;

    @Column(name = "admit_rate_per_sec", nullable = false)
    private int admitRatePerSec;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private WindowStatus status;

    protected TatkalWindow() {
    }

    public TatkalWindow(TrainRun trainRun, String classCode, Instant opensAt, Instant closesAt,
                        int admitRatePerSec, WindowStatus status) {
        this.trainRun = trainRun;
        this.classCode = classCode;
        this.opensAt = opensAt;
        this.closesAt = closesAt;
        this.admitRatePerSec = admitRatePerSec;
        this.status = status;
    }

    public Long getId() {
        return id;
    }

    public TrainRun getTrainRun() {
        return trainRun;
    }

    public String getClassCode() {
        return classCode;
    }

    public Instant getOpensAt() {
        return opensAt;
    }

    public void setOpensAt(Instant opensAt) {
        this.opensAt = opensAt;
    }

    public Instant getClosesAt() {
        return closesAt;
    }

    public void setClosesAt(Instant closesAt) {
        this.closesAt = closesAt;
    }

    public int getAdmitRatePerSec() {
        return admitRatePerSec;
    }

    public void setAdmitRatePerSec(int admitRatePerSec) {
        this.admitRatePerSec = admitRatePerSec;
    }

    public WindowStatus getStatus() {
        return status;
    }

    public void setStatus(WindowStatus status) {
        this.status = status;
    }
}
