package com.example.billing;

public class InvoiceService {

    private final TaxCalculator taxCalculator;

    public InvoiceService() {
        this.taxCalculator = new TaxCalculator();
    }

    public int totalWithTax(int subtotalCents) {
        return subtotalCents + taxCalculator.computeTax(subtotalCents);
    }
}
