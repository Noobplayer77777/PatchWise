package com.example.billing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

public class TaxCalculatorTest {

    @Test
    void computesTenPercentTax() {
        TaxCalculator calc = new TaxCalculator();
        assertEquals(100, calc.computeTax(1000));
    }
}
