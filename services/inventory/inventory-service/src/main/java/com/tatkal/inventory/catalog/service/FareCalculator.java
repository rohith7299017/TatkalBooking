package com.tatkal.inventory.catalog.service;

import com.tatkal.inventory.catalog.dto.CatalogDtos.FareQuoteResponse;
import com.tatkal.inventory.catalog.entity.ClassFare;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Pure fare calculation per Section 9:
 *   distance     = toDistanceKm - fromDistanceKm
 *   base         = baseFare + perKm * distance
 *   tatkalCharge = base * tatkalPct / 100
 *   total        = base + tatkalCharge
 * All amounts rounded to 2 decimal places (HALF_UP) in INR.
 */
public final class FareCalculator {

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final String CURRENCY_INR = "INR";

    private FareCalculator() {
    }

    public static FareQuoteResponse calculate(ClassFare classFare, int fromDistanceKm, int toDistanceKm) {
        if (toDistanceKm <= fromDistanceKm) {
            throw new IllegalArgumentException("Destination distance must exceed origin distance");
        }
        int distanceKm = toDistanceKm - fromDistanceKm;
        BigDecimal base = classFare.getBaseFare()
                .add(classFare.getPerKm().multiply(BigDecimal.valueOf(distanceKm)))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal tatkalCharge = base
                .multiply(classFare.getTatkalPct())
                .divide(HUNDRED, 2, RoundingMode.HALF_UP);
        BigDecimal total = base.add(tatkalCharge).setScale(2, RoundingMode.HALF_UP);
        return new FareQuoteResponse(base, tatkalCharge, total, CURRENCY_INR);
    }
}
