package com.example.orders.domain;

public class PercentageDiscount implements DiscountPolicy {

    private final int percent;

    public PercentageDiscount(int percent) {
        this.percent = percent;
    }

    @Override
    public Money apply(Money amount) {
        return amount.scale(100 - percent);
    }
}
