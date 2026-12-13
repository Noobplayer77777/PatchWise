package com.example.billing;

public class TaxCalculator {

    public int computeTax(int subtotalCents) {
        return (subtotalCents * 10) / 100;
    }
}
