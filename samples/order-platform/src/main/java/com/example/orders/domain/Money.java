package com.example.orders.domain;

public class Money {

    private final long cents;

    public Money(long cents) {
        this.cents = cents;
    }

    public long cents() {
        return cents;
    }

    public Money scale(int percent) {
        return new Money((cents * percent) / 100);
    }
}
