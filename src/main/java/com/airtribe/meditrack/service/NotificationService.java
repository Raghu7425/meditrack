package com.airtribe.meditrack.service;

import com.airtribe.meditrack.entity.Appointment;
import com.airtribe.meditrack.interfaces.AppointmentObserver;
import com.airtribe.meditrack.util.DateUtil;

import java.io.PrintStream;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Concrete observer that "sends" an SMS to the patient for every appointment event. In this
 * console application the message is printed and kept in an in-memory log; a real system
 * would call an SMS gateway here without changing {@link AppointmentService}.
 */
public class NotificationService implements AppointmentObserver {

    private final PrintStream out;
    private final List<String> sentMessages = new CopyOnWriteArrayList<>();
    private volatile boolean consoleOutputEnabled = true;

    /**
     * Creates the notifier.
     *
     * @param out where to print messages; {@code null} to only keep the log
     */
    public NotificationService(PrintStream out) {
        this.out = out;
    }

    @Override
    public void onAppointmentEvent(Event event, Appointment appointment) {
        String patient = appointment.getPatient().getName();
        String doctor = appointment.getDoctor().getName();
        String when = DateUtil.format(appointment.getDateTime());
        String message = switch (event) {
            case BOOKED -> String.format("Dear %s, your appointment %s with %s is confirmed for %s.",
                    patient, appointment.getId(), doctor, when);
            case RESCHEDULED -> String.format("Dear %s, your appointment %s with %s has been moved to %s.",
                    patient, appointment.getId(), doctor, when);
            case CANCELLED -> String.format("Dear %s, your appointment %s with %s on %s has been cancelled.",
                    patient, appointment.getId(), doctor, when);
            case COMPLETED -> String.format("Dear %s, thank you for visiting %s. Your bill for %s will follow.",
                    patient, doctor, appointment.getId());
        };
        String line = "[SMS to " + appointment.getPatient().getPhone() + "] " + message;
        sentMessages.add(line);
        if (consoleOutputEnabled && out != null) {
            out.println("  " + line);
        }
    }

    /** @return every message sent so far, oldest first */
    public List<String> getSentMessages() {
        return List.copyOf(sentMessages);
    }

    /** @param enabled whether messages are also printed (they are always logged) */
    public void setConsoleOutputEnabled(boolean enabled) {
        this.consoleOutputEnabled = enabled;
    }
}
