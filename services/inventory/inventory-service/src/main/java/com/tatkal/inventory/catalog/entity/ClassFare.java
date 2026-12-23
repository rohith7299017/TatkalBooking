package com.tatkal.inventory.catalog.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;

@Entity
@Table(name = "class_fares")
public class ClassFare {

    @Id
    @Column(name = "class_code", length = 8)
    private String classCode;

    @Column(name = "base_fare", nullable = false, precision = 10, scale = 2)
    private BigDecimal baseFare;

    @Column(name = "per_km", nullable = false, precision = 10, scale = 2)
    private BigDecimal perKm;

    @Column(name = "tatkal_pct", nullable = false, precision = 5, scale = 2)
    private BigDecimal tatkalPct;

    protected ClassFare() {
    }

    public ClassFare(String classCode, BigDecimal baseFare, BigDecimal perKm, BigDecimal tatkalPct) {
        this.classCode = classCode;
        this.baseFare = baseFare;
        this.perKm = perKm;
        this.tatkalPct = tatkalPct;
    }

    public String getClassCode() {
        return classCode;
    }

    public BigDecimal getBaseFare() {
        return baseFare;
    }

    public void setBaseFare(BigDecimal baseFare) {
        this.baseFare = baseFare;
    }

    public BigDecimal getPerKm() {
        return perKm;
    }

    public void setPerKm(BigDecimal perKm) {
        this.perKm = perKm;
    }

    public BigDecimal getTatkalPct() {
        return tatkalPct;
    }

    public void setTatkalPct(BigDecimal tatkalPct) {
        this.tatkalPct = tatkalPct;
    }
}
