package com.airtribe.meditrack.entity;

import com.airtribe.meditrack.exception.InvalidDataException;

import java.util.Locale;

/**
 * Life-cycle states of an {@link Appointment}.
 * <pre>
 *   CONFIRMED --cancel()-----&gt; CANCELLED
 *   CONFIRMED --complete()---&gt; COMPLETED
 *   CONFIRMED --reschedule()-&gt; CONFIRMED (new time)
 * </pre>
 * CANCELLED and COMPLETED are final.
 */
public enum AppointmentStatus {
    /** Booked and still going to happen. */
    CONFIRMED,
    /** Cancelled; the slot is free again. */
    CANCELLED,
    /** The consultation took place; a bill can be generated. */
    COMPLETED;

    /** @return {@code true} if the appointment still occupies its slot and can change */
    public boolean isActive() {
        return this == CONFIRMED;
    }

    /**
     * Parses a status name, ignoring case.
     *
     * @param value the text
     * @return the status
     */
    public static AppointmentStatus fromString(String value) {
        if (value == null || value.isBlank()) {
            throw new InvalidDataException("Appointment status must not be empty");
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new InvalidDataException("Unknown appointment status '" + value.trim() + "'", e);
        }
    }
}
