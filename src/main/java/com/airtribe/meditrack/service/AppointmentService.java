package com.airtribe.meditrack.service;

import com.airtribe.meditrack.constants.Constants;
import com.airtribe.meditrack.entity.Appointment;
import com.airtribe.meditrack.entity.AppointmentStatus;
import com.airtribe.meditrack.entity.Doctor;
import com.airtribe.meditrack.entity.Patient;
import com.airtribe.meditrack.exception.AppointmentNotFoundException;
import com.airtribe.meditrack.exception.InvalidDataException;
import com.airtribe.meditrack.interfaces.AppointmentObserver;
import com.airtribe.meditrack.util.AIHelper;
import com.airtribe.meditrack.util.DataStore;
import com.airtribe.meditrack.util.DateUtil;
import com.airtribe.meditrack.util.IdGenerator;
import com.airtribe.meditrack.util.Validator;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * Books, reschedules, cancels and completes appointments.
 *
 * <p><b>Concurrency:</b> every method that checks a slot and then changes data is
 * {@code synchronized}, so "is the slot free?" and "take the slot" happen atomically. Without
 * this, two receptionists booking the same doctor at the same moment could both succeed.</p>
 *
 * <p><b>Observer:</b> registered {@link AppointmentObserver}s are notified after every change.</p>
 */
public class AppointmentService {

    private final DataStore<Appointment> store;
    private final PatientService patientService;
    private final DoctorService doctorService;
    private final IdGenerator idGenerator;
    private final List<AppointmentObserver> observers = new CopyOnWriteArrayList<>();

    /**
     * Creates the service with the shared ID generator.
     *
     * @param store          where appointments are kept
     * @param patientService patient lookups
     * @param doctorService  doctor lookups
     */
    public AppointmentService(DataStore<Appointment> store, PatientService patientService, DoctorService doctorService) {
        this(store, patientService, doctorService, IdGenerator.getInstance());
    }

    /**
     * Creates the service.
     *
     * @param store          where appointments are kept
     * @param patientService patient lookups
     * @param doctorService  doctor lookups
     * @param idGenerator    ID source
     */
    public AppointmentService(DataStore<Appointment> store, PatientService patientService,
                              DoctorService doctorService, IdGenerator idGenerator) {
        this.store = Validator.requireNonNull(store, "Appointment store");
        this.patientService = Validator.requireNonNull(patientService, "Patient service");
        this.doctorService = Validator.requireNonNull(doctorService, "Doctor service");
        this.idGenerator = Validator.requireNonNull(idGenerator, "ID generator");
    }

    /** @param observer an observer to notify about appointment changes */
    public void addObserver(AppointmentObserver observer) {
        observers.add(Validator.requireNonNull(observer, "Observer"));
    }

    /** @param observer the observer to stop notifying */
    public void removeObserver(AppointmentObserver observer) {
        observers.remove(observer);
    }

    /**
     * Books a slot. Checks, in order: patient and doctor exist; the time is valid (future,
     * clinic hours, slot boundary); the doctor is free; the patient has nothing else then.
     *
     * @param patientId patient ID
     * @param doctorId  doctor ID
     * @param dateTime  slot start
     * @param reason    reason for the visit, may be blank
     * @return the confirmed appointment
     * @throws InvalidDataException if any check fails; a doctor clash names the next free slot
     */
    public synchronized Appointment bookAppointment(String patientId, String doctorId, LocalDateTime dateTime, String reason) {
        Patient patient = patientService.getPatient(patientId);
        Doctor doctor = doctorService.getDoctor(doctorId);
        Validator.validateAppointmentTime(dateTime);
        String cleanReason = Validator.validateReason(reason);
        ensureDoctorAvailable(doctor, dateTime, null);
        ensurePatientAvailable(patient, dateTime, null);
        Appointment appointment = new Appointment(idGenerator.nextAppointmentId(), patient, doctor, dateTime, cleanReason);
        store.add(appointment);
        notifyObservers(AppointmentObserver.Event.BOOKED, appointment);
        return appointment;
    }

    /**
     * Looks up an appointment; the ID is matched case-insensitively.
     *
     * @param id the appointment ID
     * @return the appointment
     * @throws AppointmentNotFoundException if no such appointment exists
     */
    public Appointment getAppointment(String id) throws AppointmentNotFoundException {
        return store.findById(Validator.normalizeId(id)).orElseThrow(() -> new AppointmentNotFoundException(id));
    }

    /**
     * Cancels a confirmed appointment and frees its slot.
     *
     * @param id the appointment ID
     * @return the cancelled appointment
     * @throws AppointmentNotFoundException if no such appointment exists
     */
    public synchronized Appointment cancelAppointment(String id) throws AppointmentNotFoundException {
        Appointment appointment = getAppointment(id);
        appointment.cancel();
        notifyObservers(AppointmentObserver.Event.CANCELLED, appointment);
        return appointment;
    }

    /**
     * Moves a confirmed appointment to another slot.
     *
     * @param id          the appointment ID
     * @param newDateTime the new slot start
     * @return the rescheduled appointment
     * @throws AppointmentNotFoundException if no such appointment exists
     */
    public synchronized Appointment rescheduleAppointment(String id, LocalDateTime newDateTime)
            throws AppointmentNotFoundException {
        Appointment appointment = getAppointment(id);
        if (!appointment.isActive()) {
            throw new InvalidDataException("Cannot reschedule appointment " + appointment.getId()
                    + " because it is " + appointment.getStatus());
        }
        Validator.validateAppointmentTime(newDateTime);
        if (newDateTime.equals(appointment.getDateTime())) {
            throw new InvalidDataException("Appointment " + appointment.getId() + " is already at " + DateUtil.format(newDateTime));
        }
        ensureDoctorAvailable(appointment.getDoctor(), newDateTime, appointment.getId());
        ensurePatientAvailable(appointment.getPatient(), newDateTime, appointment.getId());
        appointment.reschedule(newDateTime);
        notifyObservers(AppointmentObserver.Event.RESCHEDULED, appointment);
        return appointment;
    }

    /**
     * Marks a confirmed appointment as completed; a bill can then be generated.
     *
     * @param id the appointment ID
     * @return the completed appointment
     * @throws AppointmentNotFoundException if no such appointment exists
     */
    public synchronized Appointment completeAppointment(String id) throws AppointmentNotFoundException {
        Appointment appointment = getAppointment(id);
        appointment.complete();
        notifyObservers(AppointmentObserver.Event.COMPLETED, appointment);
        return appointment;
    }

    /**
     * Tells whether the doctor has no confirmed appointment overlapping the slot.
     *
     * @param doctorId the doctor ID
     * @param dateTime the slot start
     * @return {@code true} if free
     */
    public boolean isDoctorAvailable(String doctorId, LocalDateTime dateTime) {
        String id = Validator.normalizeId(doctorId);
        return findActiveClash(a -> a.getDoctor().getId().equals(id), dateTime, null).isEmpty();
    }

    /**
     * Finds the doctor's next free, bookable slot at or after {@code from} (never in the past).
     *
     * @param doctorId the doctor ID
     * @param from     earliest acceptable start
     * @return the slot, if one exists within the search window
     */
    public Optional<LocalDateTime> findNextAvailableSlot(String doctorId, LocalDateTime from) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime start = from.isBefore(now) ? now : from;
        return AIHelper.suggestNextSlot(start, slot -> slot.isAfter(now) && isDoctorAvailable(doctorId, slot));
    }

    /** @return all appointments in chronological order */
    public List<Appointment> getAllAppointments() {
        return store.stream().sorted().toList();
    }

    /**
     * @param patientId the patient ID
     * @return the patient's appointments in chronological order
     */
    public List<Appointment> getAppointmentsForPatient(String patientId) {
        String id = Validator.normalizeId(patientId);
        return store.stream().filter(a -> a.getPatient().getId().equals(id)).sorted().toList();
    }

    /**
     * @param doctorId the doctor ID
     * @return the doctor's appointments in chronological order
     */
    public List<Appointment> getAppointmentsForDoctor(String doctorId) {
        String id = Validator.normalizeId(doctorId);
        return store.stream().filter(a -> a.getDoctor().getId().equals(id)).sorted().toList();
    }

    /**
     * @param status the status
     * @return appointments with that status in chronological order
     */
    public List<Appointment> getAppointmentsByStatus(AppointmentStatus status) {
        return store.stream().filter(a -> a.getStatus() == status).sorted().toList();
    }

    /** @return confirmed appointments that have not started yet, soonest first */
    public List<Appointment> getUpcomingAppointments() {
        LocalDateTime now = LocalDateTime.now();
        return store.stream().filter(Appointment::isActive).filter(a -> a.getDateTime().isAfter(now)).sorted().toList();
    }

    /**
     * Refuses deletion of a patient or doctor who appears in any appointment, so saved
     * appointments and bills never point to a missing person (medical records are retained).
     *
     * @param personId the patient or doctor ID
     * @throws InvalidDataException if the person has appointments
     */
    public void ensureCanBeDeleted(String personId) {
        String id = Validator.normalizeId(personId);
        long active = store.count(a -> a.involves(id) && a.isActive());
        if (active > 0) {
            throw new InvalidDataException(id + " has " + active + " active appointment(s); cancel them before deleting");
        }
        long history = store.count(a -> a.involves(id));
        if (history > 0) {
            throw new InvalidDataException(id + " has " + history + " past appointment record(s) and cannot be deleted");
        }
    }

    /** @return the number of appointments */
    public int count() {
        return store.size();
    }

    private void ensureDoctorAvailable(Doctor doctor, LocalDateTime dateTime, String excludeId) {
        Optional<Appointment> clash = findActiveClash(a -> a.getDoctor().getId().equals(doctor.getId()), dateTime, excludeId);
        if (clash.isPresent()) {
            String suggestion = findNextAvailableSlot(doctor.getId(), dateTime)
                    .map(slot -> " Next available slot: " + DateUtil.format(slot) + ".")
                    .orElse("");
            throw new InvalidDataException(String.format("%s is already booked at %s (appointment %s).%s",
                    doctor.getName(), DateUtil.format(dateTime), clash.get().getId(), suggestion));
        }
    }

    private void ensurePatientAvailable(Patient patient, LocalDateTime dateTime, String excludeId) {
        Optional<Appointment> clash = findActiveClash(a -> a.getPatient().getId().equals(patient.getId()), dateTime, excludeId);
        if (clash.isPresent()) {
            throw new InvalidDataException(String.format("%s already has appointment %s at %s",
                    patient.getName(), clash.get().getId(), DateUtil.format(clash.get().getDateTime())));
        }
    }

    private Optional<Appointment> findActiveClash(Predicate<Appointment> owner, LocalDateTime start, String excludeId) {
        LocalDateTime end = start.plusMinutes(Constants.SLOT_DURATION_MINUTES);
        return store.stream()
                .filter(Appointment::isActive)
                .filter(owner)
                .filter(a -> !a.getId().equals(excludeId))
                .filter(a -> a.overlaps(start, end))
                .findFirst();
    }

    private void notifyObservers(AppointmentObserver.Event event, Appointment appointment) {
        for (AppointmentObserver observer : observers) {
            try {
                observer.onAppointmentEvent(event, appointment);
            } catch (RuntimeException e) {
                // A failing observer (e.g. SMS gateway down) must not undo or block the booking itself.
                System.err.println("Observer " + observer.getClass().getSimpleName() + " failed: " + e.getMessage());
            }
        }
    }
}
