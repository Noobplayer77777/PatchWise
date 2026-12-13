package com.example.inventory.service;

import com.example.inventory.model.Item;
import java.math.BigDecimal;

public interface PricingPolicy {

    BigDecimal calculateTotal(Item item, int count);
}
