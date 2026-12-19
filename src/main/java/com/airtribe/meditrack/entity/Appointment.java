package com.airtribe.meditrack.entity;

import com.airtribe.meditrack.constants.Constants;
import com.airtribe.meditrack.exception.InvalidDataException;
import com.airtribe.meditrack.interfaces.Identifiable;
import com.airtribe.meditrack.util.DateUtil;
import com.airtribe.meditrack.util.IdGenerator;
import com.airtribe.meditrack.util.Validator;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.Objects;

/**
 * A booked consultation between a {@link Patient} and a {@link Doctor} in one time slot.
 *
 * <p>State changes go through {@link #cancel()}, {@link #complete()} and
 * {@link #reschedule(LocalDateTime)}, which enforce the allowed transitions of
 * {@link AppointmentStatus}. Implements {@link Comparable} (natural order = chronological) and
 * {@link Cloneable} with a deep copy of the patient and doctor.</p>
 */
public class Appointment implements Identifiable, Serializable, Cloneable, Comparable<Appointment> {

    private static final long serialVersionUID = 1L;

    private static final Comparator<Appointment> NATURAL_ORDER = Comparator
            .comparing(Appointment::getDateTime)
            .thenComparing(Appointment::getId, IdGenerator.ID_ORDER);

    private final String id;
    private Patient patient;
    private Doctor doctor;
    private LocalDateTime dateTime;
    private final String reason;
    private AppointmentStatus status;

    /**
     * Creates a new, confirmed appointment.
     *
     * @param id       unique ID such as {@code A001}
     * @param patient  the patient
     * @param doctor   the doctor
     * @param dateTime slot start
     * @param reason   reason for the visit (blank becomes the default reason)
     */
    public Appointment(String id, Patient patient, Doctor doctor, LocalDateTime dateTime, String reason) {
        this(id, patient, doctor, dateTime, reason, AppointmentStatus.CONFIRMED);
    }

    /**
     * Creates an appointment in a given state (used when loading saved data).
     *
     * @param id       unique ID
     * @param patient  the patient
     * @param doctor   the doctor
     * @param dateTime slot start
     * @param reason   reason for the visit
     * @param status   current status
     */
    public Appointment(String id, Patient patient, Doctor doctor, LocalDateTime dateTime, String reason,
                       AppointmentStatus status) {
        this.id = Validator.validateId(id, "Appointment ID");
        this.patient = Validator.requireNonNull(patient, "Patient");
        this.doctor = Validator.requireNonNull(doctor, "Doctor");
        this.dateTime = Validator.requireNonNull(dateTime, "Appointment date/time");
        this.reason = Validator.validateReason(reason);
        this.status = Validator.requireNonNull(status, "Appointment status");
    }

    /** Cancels a confirmed appointment, freeing its slot. */
    public void cancel() {
        ensureActive("cancel");
        status = AppointmentStatus.CANCELLED;
    }

    /** Marks a confirmed appointment as completed. */
    public void complete() {
        ensureActive("complete");
        status = AppointmentStatus.COMPLETED;
    }

    /**
     * Moves a confirmed appointment to a new start time. Slot availability is checked by the
     * service layer, which can see all appointments.
     *
     * @param newDateTime the new start time
     */
    public void reschedule(LocalDateTime newDateTime) {
        ensureActive("reschedule");
        this.dateTime = Validator.requireNonNull(newDateTime, "New appointment date/time");
    }

    private void ensureActive(String action) {
        if (!status.isActive()) {
            throw new InvalidDataException(String.format("Cannot %s appointment %s because it is %s", action, id, status));
        }
    }

    /** @return {@code true} while the appointment is confirmed and occupies its slot */
    public boolean isActive() {
        return status.isActive();
    }

    /** @return the time the slot ends */
    public LocalDateTime getEndTime() {
        return dateTime.plusMinutes(Constants.SLOT_DURATION_MINUTES);
    }

    /**
     * Tells whether this appointment's slot overlaps the interval {@code [start, end)}.
     *
     * @param start interval start
     * @param end   interval end (exclusive)
     * @return {@code true} if they overlap
     */
    public boolean overlaps(LocalDateTime start, LocalDateTime end) {
        return dateTime.isBefore(end) && start.isBefore(getEndTime());
    }

    /**
     * Tells whether the given person (patient or doctor) takes part in this appointment.
     *
     * @param personId the person's ID
     * @return {@code true} if involved
     */
    public boolean involves(String personId) {
        return patient.getId().equals(personId) || doctor.getId().equals(personId);
    }

    @Override
    public String getId() {
        return id;
    }

    /** @return the patient */
    public Patient getPatient() {
        return patient;
    }

    /** @return the doctor */
    public Doctor getDoctor() {
        return doctor;
    }

    /** @return the slot start */
    public LocalDateTime getDateTime() {
        return dateTime;
    }

    /** @return the reason for the visit */
    public String getReason() {
        return reason;
    }

    /** @return the current status */
    public AppointmentStatus getStatus() {
        return status;
    }

    /** @return one formatted table row */
    public String toDisplayString() {
        return String.format("%-5s | %s | %-5s %-20s | %-5s %-22s | %-9s | %s",
                id, DateUtil.format(dateTime), patient.getId(), patient.getName(),
                doctor.getId(), doctor.getName(), status, reason);
    }

    /**
     * Deep copy: patient and doctor are cloned too, so changing the copy's patient (for example
     * adding medical history) never affects the original appointment.
     *
     * @return an independent copy
     */
    @Override
    public Appointment clone() {
        try {
            Appointment copy = (Appointment) super.clone();
            copy.patient = patient.clone();
            copy.doctor = doctor.clone();
            return copy;
        } catch (CloneNotSupportedException e) {
            throw new AssertionError("Appointment implements Cloneable", e);
        }
    }

    @Override
    public int compareTo(Appointment other) {
        return NATURAL_ORDER.compare(this, other);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Appointment)) {
            return false;
        }
        return id.equals(((Appointment) other).id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    @Override
    public String toString() {
        return "Appointment{id='" + id + "', patient=" + patient.getId() + ", doctor=" + doctor.getId()
                + ", dateTime=" + DateUtil.format(dateTime) + ", status=" + status + "}";
    }
}
