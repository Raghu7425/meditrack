package com.airtribe.meditrack.exception;

/**
 * Thrown when input or persisted data breaks a validation or business rule
 * (bad phone number, double booking, paying a bill twice, ...).
 *
 * <p>It is <em>unchecked</em>: these errors are caused by the caller's data and can happen
 * almost anywhere, so forcing every method to declare them would only add noise. The console
 * layer catches it in one place and shows the message to the user. The two-argument
 * constructor supports exception chaining so the root cause (for example a
 * {@link java.time.format.DateTimeParseException}) is never lost.</p>
 */
public class InvalidDataException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a user-facing message.
     *
     * @param message what was wrong with the data
     */
    public InvalidDataException(String message) {
        super(message);
    }

    /**
     * Creates the exception and chains the low-level cause.
     *
     * @param message what was wrong with the data
     * @param cause   the original exception
     */
    public InvalidDataException(String message, Throwable cause) {
        super(message, cause);
    }
}
