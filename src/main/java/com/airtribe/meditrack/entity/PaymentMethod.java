package com.airtribe.meditrack.entity;

import com.airtribe.meditrack.exception.InvalidDataException;

import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/** Ways a bill can be paid. */
public enum PaymentMethod {
    /** Cash at the counter. */
    CASH,
    /** Debit or credit card. */
    CARD,
    /** Unified Payments Interface (mobile payment). */
    UPI,
    /** Settled by the patient's insurer. */
    INSURANCE;

    /**
     * Parses a payment method name, ignoring case.
     *
     * @param value the text
     * @return the payment method
     */
    public static PaymentMethod fromString(String value) {
        if (value == null || value.isBlank()) {
            throw new InvalidDataException("Payment method must not be empty");
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new InvalidDataException("Unknown payment method '" + value.trim() + "'. Use one of: " + options(), e);
        }
    }

    /** @return the allowed values as {@code CASH/CARD/UPI/INSURANCE} */
    public static String options() {
        return Arrays.stream(values()).map(Enum::name).collect(Collectors.joining("/"));
    }
}
