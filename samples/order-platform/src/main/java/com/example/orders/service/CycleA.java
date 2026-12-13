package com.example.orders.service;

public class CycleA {

    private CycleB partner;

    public void ping() {
        if (partner != null) {
            partner.pong();
        }
    }
}
