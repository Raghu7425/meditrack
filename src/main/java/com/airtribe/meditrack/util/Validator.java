package com.airtribe.meditrack.util;

import com.airtribe.meditrack.constants.Constants;
import com.airtribe.meditrack.exception.InvalidDataException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Stateless validation helpers. Every method either returns a cleaned-up (trimmed,
 * normalised) value or throws {@link InvalidDataException} with a message that can be shown
 * to the user as-is.
 */
public final class Validator {

    private static final Pattern NAME_PATTERN = Pattern.compile("^[A-Za-z][A-Za-z .'-]*$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^(\\+\\d{1,3})?\\d{10}$");
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}$");
    private static final Pattern ID_PATTERN = Pattern.compile("^[A-Z]\\d{3,9}$");
    private static final int MAX_EMAIL_LENGTH = 100;

    private Validator() {
        throw new AssertionError("Validator must not be instantiated");
    }

    /**
     * Rejects {@code null}, empty and whitespace-only strings.
     *
     * @param value     the value to check
     * @param fieldName name used in the error message
     * @return the trimmed value
     */
    public static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new InvalidDataException(fieldName + " must not be empty");
        }
        return value.trim();
    }

    /**
     * Rejects {@code null}.
     *
     * @param value     the value to check
     * @param fieldName name used in the error message
     * @param <T>       the value type
     * @return the value
     */
    public static <T> T requireNonNull(T value, String fieldName) {
        if (value == null) {
            throw new InvalidDataException(fieldName + " is required");
        }
        return value;
    }

    /**
     * Trims and upper-cases an ID typed by a user so {@code " p001"} finds {@code P001}.
     *
     * @param id the raw ID (may be {@code null})
     * @return the normalised ID, or {@code null} if the input was {@code null}
     */
    public static String normalizeId(String id) {
        return id == null ? null : id.trim().toUpperCase(Locale.ROOT);
    }

    /**
     * Checks that an ID looks like {@code P001}: one capital letter followed by 3-9 digits.
     *
     * @param id        the ID
     * @param fieldName name used in the error message
     * @return the normalised ID
     */
    public static String validateId(String id, String fieldName) {
        String value = normalizeId(requireNonBlank(id, fieldName));
        if (!ID_PATTERN.matcher(value).matches()) {
            throw new InvalidDataException(fieldName + " '" + id.trim() + "' is not a valid identifier (expected e.g. P001)");
        }
        return value;
    }

    /**
     * Validates a person's name: 2-50 characters, letters plus space, dot, apostrophe, hyphen.
     *
     * @param name the raw name
     * @return the trimmed name with repeated spaces collapsed
     */
    public static String validateName(String name) {
        String value = requireNonBlank(name, "Name").replaceAll("\\s+", " ");
        if (value.length() < 2 || value.length() > Constants.MAX_NAME_LENGTH) {
            throw new InvalidDataException("Name must be between 2 and " + Constants.MAX_NAME_LENGTH + " characters");
        }
        if (!NAME_PATTERN.matcher(value).matches()) {
            throw new InvalidDataException("Name '" + value + "' may contain only letters, spaces, dots, apostrophes and hyphens");
        }
        return value;
    }

    /**
     * Validates an age.
     *
     * @param age        the age in years
     * @param minimumAge the youngest allowed age for this kind of person
     * @return the age
     */
    public static int validateAge(int age, int minimumAge) {
        if (age < minimumAge || age > Constants.MAX_AGE) {
            throw new InvalidDataException("Age must be between " + minimumAge + " and " + Constants.MAX_AGE + ", got " + age);
        }
        return age;
    }

    /**
     * Validates a phone number: 10 digits with an optional {@code +country} prefix.
     * Spaces and hyphens are removed first.
     *
     * @param phone the raw phone number
     * @return the phone number without spaces or hyphens
     */
    public static String validatePhone(String phone) {
        String value = requireNonBlank(phone, "Phone number").replaceAll("[\\s-]", "");
        if (!PHONE_PATTERN.matcher(value).matches()) {
            throw new InvalidDataException("Phone number '" + phone.trim()
                    + "' must have 10 digits, optionally prefixed with a country code such as +91");
        }
        return value;
    }

    /**
     * Validates an optional email address.
     *
     * @param email the raw email; blank means "no email"
     * @return the lower-cased email, or an empty string when none was given
     */
    public static String validateEmail(String email) {
        if (email == null || email.isBlank()) {
            return "";
        }
        String value = email.trim().toLowerCase(Locale.ROOT);
        if (value.length() > MAX_EMAIL_LENGTH || !EMAIL_PATTERN.matcher(value).matches()) {
            throw new InvalidDataException("Email address '" + email.trim() + "' is not valid");
        }
        return value;
    }

    /**
     * Validates a consultation fee: greater than zero and at most the configured maximum.
     *
     * @param fee the fee
     * @return the fee rounded to 2 decimal places
     */
    public static BigDecimal validateFee(BigDecimal fee) {
        requireNonNull(fee, "Consultation fee");
        if (fee.signum() <= 0) {
            throw new InvalidDataException("Consultation fee must be greater than zero");
        }
        if (fee.compareTo(Constants.MAX_CONSULTATION_FEE) > 0) {
            throw new InvalidDataException("Consultation fee must not exceed " + Constants.MAX_CONSULTATION_FEE.toPlainString());
        }
        return fee.setScale(Constants.MONEY_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * Validates a doctor's years of experience against their age.
     *
     * @param years years of experience
     * @param age   the doctor's age
     * @return the years of experience
     */
    public static int validateExperience(int years, int age) {
        if (years < 0 || years > Constants.MAX_EXPERIENCE_YEARS) {
            throw new InvalidDataException("Years of experience must be between 0 and " + Constants.MAX_EXPERIENCE_YEARS);
        }
        if (years > age - Constants.PRACTICE_START_AGE) {
            throw new InvalidDataException("Years of experience (" + years + ") is not plausible for age " + age);
        }
        return years;
    }

    /**
     * Validates one medical history entry, e.g. "Asthma".
     *
     * @param entry the raw entry
     * @return the trimmed entry
     */
    public static String validateMedicalHistoryEntry(String entry) {
        String value = requireNonBlank(entry, "Medical history entry").replaceAll("\\s+", " ");
        if (value.length() > Constants.MAX_HISTORY_ENTRY_LENGTH) {
            throw new InvalidDataException("Medical history entry must be at most " + Constants.MAX_HISTORY_ENTRY_LENGTH + " characters");
        }
        if (value.contains(Constants.LIST_SEPARATOR)) {
            throw new InvalidDataException("Medical history entry must not contain '" + Constants.LIST_SEPARATOR + "'");
        }
        return value;
    }

    /**
     * Validates the reason for an appointment; a blank reason becomes the default reason.
     *
     * @param reason the raw reason
     * @return the cleaned-up reason
     */
    public static String validateReason(String reason) {
        if (reason == null || reason.isBlank()) {
            return Constants.DEFAULT_APPOINTMENT_REASON;
        }
        String value = reason.trim().replaceAll("\\s+", " ");
        if (value.length() > Constants.MAX_REASON_LENGTH) {
            throw new InvalidDataException("Reason must be at most " + Constants.MAX_REASON_LENGTH + " characters");
        }
        return value;
    }

    /**
     * Validates a requested appointment start time against the current time.
     *
     * @param dateTime the requested start time
     * @return the start time
     * @see #validateAppointmentTime(LocalDateTime, LocalDateTime)
     */
    public static LocalDateTime validateAppointmentTime(LocalDateTime dateTime) {
        return validateAppointmentTime(dateTime, LocalDateTime.now());
    }

    /**
     * Validates a requested appointment start time: it must be in the future, at most
     * {@value Constants#MAX_BOOKING_DAYS_AHEAD} days ahead, inside clinic hours and on a slot
     * boundary. Taking {@code now} as a parameter keeps the rule testable.
     *
     * @param dateTime the requested start time
     * @param now      the reference "current" time
     * @return the start time
     */
    public static LocalDateTime validateAppointmentTime(LocalDateTime dateTime, LocalDateTime now) {
        requireNonNull(dateTime, "Appointment date/time");
        if (!dateTime.isAfter(now)) {
            throw new InvalidDataException("Appointment time " + DateUtil.format(dateTime) + " is in the past");
        }
        if (dateTime.isAfter(now.plusDays(Constants.MAX_BOOKING_DAYS_AHEAD))) {
            throw new InvalidDataException("Appointments can be booked at most " + Constants.MAX_BOOKING_DAYS_AHEAD + " days in advance");
        }
        if (!DateUtil.isWithinClinicHours(dateTime)) {
            throw new InvalidDataException("Appointments must start between " + Constants.CLINIC_OPENING_TIME + " and "
                    + DateUtil.lastSlotStart() + " (clinic hours " + Constants.CLINIC_OPENING_TIME + "-" + Constants.CLINIC_CLOSING_TIME + ")");
        }
        if (!DateUtil.isSlotAligned(dateTime)) {
            throw new InvalidDataException("Appointments must start on a " + Constants.SLOT_DURATION_MINUTES
                    + "-minute boundary (e.g. 10:00 or 10:30)");
        }
        return dateTime;
    }

    /**
     * Validates an age range used for searching.
     *
     * @param minAge lower bound (inclusive)
     * @param maxAge upper bound (inclusive)
     */
    public static void validateAgeRange(int minAge, int maxAge) {
        if (minAge < Constants.MIN_AGE || maxAge > Constants.MAX_AGE || minAge > maxAge) {
            throw new InvalidDataException("Invalid age range " + minAge + "-" + maxAge);
        }
    }

    /**
     * Parses a whole number typed by a user, chaining the {@link NumberFormatException}.
     *
     * @param text      the raw text
     * @param fieldName name used in the error message
     * @return the parsed number
     */
    public static int parseInt(String text, String fieldName) {
        String value = requireNonBlank(text, fieldName);
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new InvalidDataException(fieldName + " must be a whole number, got '" + value + "'", e);
        }
    }

    /**
     * Parses a decimal amount typed by a user, chaining the {@link NumberFormatException}.
     *
     * @param text      the raw text
     * @param fieldName name used in the error message
     * @return the parsed amount
     */
    public static BigDecimal parseAmount(String text, String fieldName) {
        String value = requireNonBlank(text, fieldName);
        try {
            return new BigDecimal(value);
        } catch (NumberFormatException e) {
            throw new InvalidDataException(fieldName + " must be a number, got '" + value + "'", e);
        }
    }
}
