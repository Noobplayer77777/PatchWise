package com.example.orders.domain;

public interface DiscountPolicy {

    Money apply(Money amount);
}
