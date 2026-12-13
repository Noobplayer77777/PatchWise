package com.example.billing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

public class InvoiceServiceTest {

    @Test
    void calculatesTotalWithTax() {
        InvoiceService service = new InvoiceService();
        assertEquals(1100, service.totalWithTax(1000));
    }
}
