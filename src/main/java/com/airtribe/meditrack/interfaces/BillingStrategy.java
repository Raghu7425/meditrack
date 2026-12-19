package com.airtribe.meditrack.interfaces;

import java.math.BigDecimal;

/**
 * Strategy pattern: one pricing policy, i.e. how much discount a consultation gets.
 * New policies (insurance, staff discount, ...) can be added without touching the billing code.
 */
@FunctionalInterface
public interface BillingStrategy {

    /**
     * Calculates the discount for the given consultation fee.
     *
     * @param consultationFee the doctor's fee before discount
     * @return the discount amount (never negative, never more than the fee)
     */
    BigDecimal calculateDiscount(BigDecimal consultationFee);

    /**
     * Returns a short, human-readable policy name printed on the bill.
     *
     * @return the policy name
     */
    default String getName() {
        return getClass().getSimpleName();
    }
}
