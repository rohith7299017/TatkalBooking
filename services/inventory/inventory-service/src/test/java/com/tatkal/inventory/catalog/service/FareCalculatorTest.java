package com.tatkal.inventory.catalog.service;

import com.tatkal.inventory.catalog.dto.CatalogDtos.FareQuoteResponse;
import com.tatkal.inventory.catalog.entity.ClassFare;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FareCalculatorTest {

    @Test
    void calculatesSleeperFareMatchingHandCheckedFormula() {
        // SL: base=120.00, perKm=0.45, tatkalPct=30.00, distance=1090-195 = 895 km
        // base   = 120.00 + 0.45 * 895 = 120.00 + 402.75 = 522.75
        // tatkal = 522.75 * 30 / 100   = 156.825 -> HALF_UP 156.83
        // total  = 522.75 + 156.83     = 679.58
        ClassFare sl = new ClassFare("SL", new BigDecimal("120.00"), new BigDecimal("0.45"), new BigDecimal("30.00"));

        FareQuoteResponse quote = FareCalculator.calculate(sl, 195, 1090);

        assertThat(quote.base()).isEqualByComparingTo("522.75");
        assertThat(quote.tatkalCharge()).isEqualByComparingTo("156.83");
        assertThat(quote.total()).isEqualByComparingTo("679.58");
        assertThat(quote.currency()).isEqualTo("INR");
    }

    @Test
    void calculates3AFareExactWithoutRounding() {
        // 3A: base=350.00, perKm=1.15, tatkalPct=30.00, distance=700 km
        // base   = 350.00 + 805.00 = 1155.00
        // tatkal = 1155.00 * 0.30  = 346.50
        // total  = 1501.50
        ClassFare threeAc = new ClassFare("3A", new BigDecimal("350.00"), new BigDecimal("1.15"), new BigDecimal("30.00"));

        FareQuoteResponse quote = FareCalculator.calculate(threeAc, 0, 700);

        assertThat(quote.base()).isEqualByComparingTo("1155.00");
        assertThat(quote.tatkalCharge()).isEqualByComparingTo("346.50");
        assertThat(quote.total()).isEqualByComparingTo("1501.50");
    }

    @Test
    void rejectsNonPositiveDistance() {
        ClassFare fare = new ClassFare("2A", new BigDecimal("550.00"), new BigDecimal("1.65"), new BigDecimal("30.00"));

        assertThatThrownBy(() -> FareCalculator.calculate(fare, 200, 200))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FareCalculator.calculate(fare, 300, 200))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
