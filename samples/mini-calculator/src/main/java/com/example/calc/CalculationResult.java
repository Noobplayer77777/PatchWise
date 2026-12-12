package com.example.calc;

public record CalculationResult(Operation operation, int value) {

    public boolean isPositive() {
        return value > 0;
    }
}
