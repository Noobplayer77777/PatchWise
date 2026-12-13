package com.example.orders.service;

public class CycleB {

    private CycleA partner;

    public void pong() {
        if (partner != null) {
            partner.ping();
        }
    }
}
