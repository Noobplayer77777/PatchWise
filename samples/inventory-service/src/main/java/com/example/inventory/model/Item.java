package com.example.inventory.model;

import java.math.BigDecimal;

public class Item {

    private static final int DEFAULT_REORDER_THRESHOLD = 5;

    private final String sku;
    private int quantity;
    private BigDecimal unitPrice;

    public Item(String sku, int quantity, BigDecimal unitPrice) {
        this.sku = sku;
        this.quantity = quantity;
        this.unitPrice = unitPrice;
    }

    public String getSku() {
        return sku;
    }

    public int getQuantity() {
        return quantity;
    }

    public ItemStatus status() {
        if (quantity <= 0) {
            return ItemStatus.OUT_OF_STOCK;
        }
        if (quantity <= DEFAULT_REORDER_THRESHOLD) {
            return ItemStatus.LOW_STOCK;
        }
        return ItemStatus.IN_STOCK;
    }
}
