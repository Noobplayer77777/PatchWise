package com.example.orders.service;

import com.example.orders.domain.DiscountPolicy;
import com.example.orders.domain.Money;

public class OrderService {

    private final DiscountPolicy discountPolicy;

    public OrderService(DiscountPolicy discountPolicy) {
        this.discountPolicy = discountPolicy;
    }

    public Money checkout(Money subtotal) {
        return discountPolicy.apply(subtotal);
    }
}
