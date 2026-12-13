package com.example.billing;

import org.junit.Assert;
import org.junit.Test;

public class LegacyBillingJUnit4Test {

    @Test
    public void legacyTaxCheck() {
        TaxCalculator calc = new TaxCalculator();
        Assert.assertEquals(50, calc.computeTax(500));
    }
}
