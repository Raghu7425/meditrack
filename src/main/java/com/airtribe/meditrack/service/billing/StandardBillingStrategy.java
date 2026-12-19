package com.airtribe.meditrack.service.billing;

import com.airtribe.meditrack.interfaces.BillingStrategy;

import java.math.BigDecimal;

/** Default pricing: no discount. */
public class StandardBillingStrategy implements BillingStrategy {

    @Override
    public BigDecimal calculateDiscount(BigDecimal consultationFee) {
        return BigDecimal.ZERO;
    }

    @Override
    public String getName() {
        return "Standard";
    }
}
