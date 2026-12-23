package com.tatkal.inventory.catalog.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "coaches")
public class Coach {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "train_id", nullable = false)
    private Train train;

    @Column(name = "coach_no", nullable = false, length = 16)
    private String coachNo;

    @Column(name = "class_code", nullable = false, length = 8)
    private String classCode;

    @Column(name = "seat_count", nullable = false)
    private int seatCount;

    protected Coach() {
    }

    public Coach(Train train, String coachNo, String classCode, int seatCount) {
        this.train = train;
        this.coachNo = coachNo;
        this.classCode = classCode;
        this.seatCount = seatCount;
    }

    public Long getId() {
        return id;
    }

    public Train getTrain() {
        return train;
    }

    public String getCoachNo() {
        return coachNo;
    }

    public String getClassCode() {
        return classCode;
    }

    public int getSeatCount() {
        return seatCount;
    }
}
