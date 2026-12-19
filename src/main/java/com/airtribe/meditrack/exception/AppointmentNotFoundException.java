package com.airtribe.meditrack.exception;

/**
 * Thrown when an operation refers to an appointment ID that does not exist.
 *
 * <p>This is a <em>checked</em> exception on purpose: looking up an appointment by an ID typed
 * by a user is an expected, recoverable situation, and the compiler forces every caller
 * (cancel, reschedule, complete, billing) to decide how to handle it.</p>
 */
public class AppointmentNotFoundException extends Exception {

    private static final long serialVersionUID = 1L;

    private final String appointmentId;

    /**
     * Creates the exception for the given missing ID.
     *
     * @param appointmentId the ID that could not be found
     */
    public AppointmentNotFoundException(String appointmentId) {
        super("No appointment found with ID '" + appointmentId + "'");
        this.appointmentId = appointmentId;
    }

    /**
     * Returns the ID that could not be found.
     *
     * @return the missing appointment ID
     */
    public String getAppointmentId() {
        return appointmentId;
    }
}
