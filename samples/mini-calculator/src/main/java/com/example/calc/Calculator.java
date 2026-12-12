package com.example.calc;

import java.util.Objects;

public class Calculator {

    public CalculationResult add(int a, int b) {
        return new CalculationResult(Operation.ADD, a + b);
    }

    public CalculationResult subtract(int a, int b) {
        return new CalculationResult(Operation.SUBTRACT, a - b);
    }

    public CalculationResult divide(int a, int b) {
        if (b == 0) {
            throw new IllegalArgumentException("Divisor must not be zero");
        }
        return new CalculationResult(Operation.DIVIDE, a / b);
    }

    public String format(CalculationResult result) {
        Objects.requireNonNull(result, "result must not be null");
        return result.operation() + "=" + result.value();
    }
}
