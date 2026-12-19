package com.airtribe.meditrack.interfaces;

import com.airtribe.meditrack.entity.PaymentMethod;

import java.math.BigDecimal;

/**
 * Something that can be paid for, such as a {@link com.airtribe.meditrack.entity.Bill}.
 */
public interface Payable {

    /**
     * Returns the amount still to be paid (zero once paid).
     *
     * @return the outstanding amount
     */
    BigDecimal getAmountDue();

    /**
     * Records a payment of the full amount.
     *
     * @param method how the payment was made
     * @throws com.airtribe.meditrack.exception.InvalidDataException if it was already paid
     */
    void pay(PaymentMethod method);

    /**
     * Tells whether the item has been paid.
     *
     * @return {@code true} once paid
     */
    boolean isPaid();

    /**
     * Returns {@code PAID} or {@code UNPAID}; a default method shared by every implementation.
     *
     * @return the payment status label
     */
    default String getPaymentStatus() {
        return isPaid() ? "PAID" : "UNPAID";
    }
}
