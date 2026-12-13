package com.example.orders;

import com.example.orders.domain.Money;
import com.example.orders.domain.PercentageDiscount;
import com.example.orders.service.OrderService;

public class OrderServiceTest {

    public void testsCheckout() {
        OrderService service = new OrderService(new PercentageDiscount(10));
        service.checkout(new Money(1000));
    }
}
