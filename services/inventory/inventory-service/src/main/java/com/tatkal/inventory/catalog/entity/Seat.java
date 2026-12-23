package com.tatkal.inventory.catalog.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "seats")
public class Seat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "coach_id", nullable = false)
    private Coach coach;

    @Column(name = "seat_no", nullable = false)
    private int seatNo;

    @Column(name = "berth_type", nullable = false, length = 8)
    private String berthType;

    protected Seat() {
    }

    public Seat(Coach coach, int seatNo, String berthType) {
        this.coach = coach;
        this.seatNo = seatNo;
        this.berthType = berthType;
    }

    public Long getId() {
        return id;
    }

    public Coach getCoach() {
        return coach;
    }

    public int getSeatNo() {
        return seatNo;
    }

    public String getBerthType() {
        return berthType;
    }
}
