package com.airtribe.meditrack.util;

import com.airtribe.meditrack.constants.Constants;
import com.airtribe.meditrack.exception.InvalidDataException;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;

/**
 * Date/time helpers built on the immutable, thread-safe {@code java.time} API.
 */
public final class DateUtil {

    /** Formatter for {@value Constants#DATE_TIME_PATTERN}; STRICT rejects dates such as Feb 30. */
    public static final DateTimeFormatter FORMATTER =
            DateTimeFormatter.ofPattern(Constants.DATE_TIME_PATTERN).withResolverStyle(ResolverStyle.STRICT);

    private DateUtil() {
        throw new AssertionError("DateUtil must not be instantiated");
    }

    /**
     * Parses text such as {@code 2026-12-20 10:30}.
     *
     * @param text the text to parse
     * @return the parsed date-time
     * @throws InvalidDataException if the text is blank or not in the expected format; the
     *                              original {@link DateTimeParseException} is chained as cause
     */
    public static LocalDateTime parseDateTime(String text) {
        String value = Validator.requireNonBlank(text, "Date/time");
        try {
            return LocalDateTime.parse(value, FORMATTER);
        } catch (DateTimeParseException e) {
            throw new InvalidDataException("Invalid date/time '" + value + "'. Expected format " + Constants.DATE_TIME_HINT, e);
        }
    }

    /**
     * Formats a date-time, or returns an empty string for {@code null}.
     *
     * @param dateTime the value to format
     * @return the formatted text
     */
    public static String format(LocalDateTime dateTime) {
        return dateTime == null ? "" : dateTime.format(FORMATTER);
    }

    /**
     * Returns the latest time at which a slot may start so that it ends by closing time.
     *
     * @return closing time minus one slot
     */
    public static LocalTime lastSlotStart() {
        return Constants.CLINIC_CLOSING_TIME.minusMinutes(Constants.SLOT_DURATION_MINUTES);
    }

    /**
     * Tells whether a slot starting at {@code dateTime} lies fully inside clinic hours.
     *
     * @param dateTime the slot start
     * @return {@code true} if the slot starts at or after opening and ends by closing time
     */
    public static boolean isWithinClinicHours(LocalDateTime dateTime) {
        LocalTime time = dateTime.toLocalTime();
        return !time.isBefore(Constants.CLINIC_OPENING_TIME) && !time.isAfter(lastSlotStart());
    }

    /**
     * Tells whether the time falls exactly on a slot boundary (e.g. 10:00 or 10:30).
     *
     * @param dateTime the time to check
     * @return {@code true} if aligned
     */
    public static boolean isSlotAligned(LocalDateTime dateTime) {
        return dateTime.getSecond() == 0 && dateTime.getNano() == 0
                && dateTime.getMinute() % Constants.SLOT_DURATION_MINUTES == 0;
    }

    /**
     * Returns the earliest bookable slot start that is at or after {@code from}: rounds up to the
     * next slot boundary and moves to the next opening time when outside clinic hours.
     *
     * @param from the earliest acceptable time
     * @return the slot start
     */
    public static LocalDateTime nextSlot(LocalDateTime from) {
        LocalDateTime candidate = from.withSecond(0).withNano(0);
        if (!candidate.equals(from)) {
            candidate = candidate.plusMinutes(1);
        }
        int remainder = candidate.getMinute() % Constants.SLOT_DURATION_MINUTES;
        if (remainder != 0) {
            candidate = candidate.plusMinutes(Constants.SLOT_DURATION_MINUTES - remainder);
        }
        LocalTime time = candidate.toLocalTime();
        if (time.isBefore(Constants.CLINIC_OPENING_TIME)) {
            return candidate.toLocalDate().atTime(Constants.CLINIC_OPENING_TIME);
        }
        if (time.isAfter(lastSlotStart())) {
            return candidate.toLocalDate().plusDays(1).atTime(Constants.CLINIC_OPENING_TIME);
        }
        return candidate;
    }
}
