package com.example.inventory.service;

import com.example.inventory.model.Item;
import com.example.inventory.model.ItemStatus;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

public class InventoryService {

    private final Map<String, Item> catalog = new HashMap<>();

    public void register(Item item) {
        catalog.put(item.getSku(), item);
    }

    public Optional<ItemStatus> checkStatus(String sku) {
        return Optional.ofNullable(catalog.get(sku)).map(Item::status);
    }

    public static class Snapshot {
        private final int itemCount;
        private final BigDecimal totalValue;

        public Snapshot(int itemCount, BigDecimal totalValue) {
            this.itemCount = itemCount;
            this.totalValue = totalValue;
        }

        public int getItemCount() {
            return itemCount;
        }

        public BigDecimal getTotalValue() {
            return totalValue;
        }
    }
}
