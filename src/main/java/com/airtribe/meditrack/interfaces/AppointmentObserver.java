package com.airtribe.meditrack.interfaces;

import com.airtribe.meditrack.entity.Appointment;

/**
 * Observer pattern: gets told about appointment life-cycle events.
 * {@link com.airtribe.meditrack.service.AppointmentService} is the subject; it does not know
 * what observers do (send an SMS, write an audit log, ...), which keeps it closed for
 * modification but open for extension.
 *
 * <p>Being a functional interface, an observer can also be a lambda.</p>
 */
@FunctionalInterface
public interface AppointmentObserver {

    /** The kinds of events an observer can receive. */
    enum Event {
        /** A new appointment was booked. */
        BOOKED,
        /** An appointment was moved to another slot. */
        RESCHEDULED,
        /** An appointment was cancelled. */
        CANCELLED,
        /** The consultation took place. */
        COMPLETED
    }

    /**
     * Called after the appointment changed.
     *
     * @param event       what happened
     * @param appointment the appointment, already in its new state
     */
    void onAppointmentEvent(Event event, Appointment appointment);
}
