package com.airtribe.meditrack.service;

import com.airtribe.meditrack.constants.Constants;
import com.airtribe.meditrack.entity.Patient;
import com.airtribe.meditrack.exception.InvalidDataException;
import com.airtribe.meditrack.interfaces.Searchable;
import com.airtribe.meditrack.util.DataStore;
import com.airtribe.meditrack.util.IdGenerator;
import com.airtribe.meditrack.util.Validator;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Registers, finds, updates and removes patients.
 *
 * <p>Single responsibility: patient data only. Storage is injected (dependency inversion), so
 * tests can pass a fresh {@link DataStore}. The three {@code search} methods are an example of
 * method <b>overloading</b> (compile-time polymorphism).</p>
 */
public class PatientService implements Searchable<Patient> {

    private final DataStore<Patient> store;
    private final IdGenerator idGenerator;

    /**
     * Creates the service with the shared ID generator.
     *
     * @param store where patients are kept
     */
    public PatientService(DataStore<Patient> store) {
        this(store, IdGenerator.getInstance());
    }

    /**
     * Creates the service.
     *
     * @param store       where patients are kept
     * @param idGenerator ID source
     */
    public PatientService(DataStore<Patient> store, IdGenerator idGenerator) {
        this.store = Validator.requireNonNull(store, "Patient store");
        this.idGenerator = Validator.requireNonNull(idGenerator, "ID generator");
    }

    /**
     * Validates the details, assigns a new ID and stores the patient. Everything is validated
     * <em>before</em> an ID is taken, so rejected input never leaves gaps in the ID sequence.
     *
     * @param name           full name
     * @param age            age in years
     * @param phone          phone number (must be unique among patients)
     * @param email          email, may be blank
     * @param medicalHistory past conditions, may be empty
     * @return the registered patient
     */
    public synchronized Patient registerPatient(String name, int age, String phone, String email,
                                                List<String> medicalHistory) {
        Validator.validateName(name);
        Validator.validateAge(age, Constants.MIN_AGE);
        String cleanPhone = Validator.validatePhone(phone);
        Validator.validateEmail(email);
        if (medicalHistory != null) {
            medicalHistory.forEach(Validator::validateMedicalHistoryEntry);
        }
        ensurePhoneUnique(cleanPhone, null);
        Patient patient = new Patient(idGenerator.nextPatientId(), name, age, cleanPhone, email, medicalHistory);
        return store.add(patient);
    }

    /**
     * Looks up a patient; the ID is matched case-insensitively.
     *
     * @param id the patient ID
     * @return the patient, if found
     */
    public Optional<Patient> findById(String id) {
        return store.findById(Validator.normalizeId(id));
    }

    /**
     * Returns the patient or fails with a clear message.
     *
     * @param id the patient ID
     * @return the patient
     * @throws InvalidDataException if no such patient exists
     */
    public Patient getPatient(String id) {
        return findById(id).orElseThrow(() -> new InvalidDataException("No patient found with ID '" + id + "'"));
    }

    /** @return all patients sorted by ID */
    public List<Patient> getAllPatients() {
        return store.findAll();
    }

    /** @return all patients sorted by name (case-insensitive), using a {@link Comparator} */
    public List<Patient> getPatientsSortedByName() {
        return store.stream()
                .sorted(Comparator.comparing(Patient::getName, String.CASE_INSENSITIVE_ORDER).thenComparing(Patient::getId))
                .toList();
    }

    /**
     * Free-text search over ID, name, phone and email.
     *
     * @param keyword text to look for; blank returns everyone
     * @return matching patients sorted by ID
     */
    @Override
    public List<Patient> search(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return getAllPatients();
        }
        return store.findAll(p -> Searchable.matches(p.getId(), keyword) || Searchable.matches(p.getName(), keyword)
                || Searchable.matches(p.getPhone(), keyword) || Searchable.matches(p.getEmail(), keyword));
    }

    /**
     * Overload: patients of exactly this age.
     *
     * @param age the age
     * @return matching patients
     */
    public List<Patient> search(int age) {
        return store.findAll(p -> p.getAge() == age);
    }

    /**
     * Overload: patients whose age is within {@code [minAge, maxAge]}.
     *
     * @param minAge lower bound (inclusive)
     * @param maxAge upper bound (inclusive)
     * @return matching patients
     */
    public List<Patient> search(int minAge, int maxAge) {
        Validator.validateAgeRange(minAge, maxAge);
        return store.findAll(p -> p.getAge() >= minAge && p.getAge() <= maxAge);
    }

    /**
     * Updates contact details; {@code null} keeps the current value.
     *
     * @param id    the patient ID
     * @param phone new phone number or {@code null}
     * @param email new email or {@code null}
     * @return the updated patient
     */
    public synchronized Patient updateContact(String id, String phone, String email) {
        Patient patient = getPatient(id);
        String cleanPhone = phone == null ? null : Validator.validatePhone(phone);
        String cleanEmail = email == null ? null : Validator.validateEmail(email);
        if (cleanPhone != null) {
            ensurePhoneUnique(cleanPhone, patient.getId());
            patient.setPhone(cleanPhone);
        }
        if (cleanEmail != null) {
            patient.setEmail(cleanEmail);
        }
        return patient;
    }

    /**
     * Adds a medical history entry.
     *
     * @param id    the patient ID
     * @param entry the condition
     * @return the updated patient
     */
    public Patient addMedicalHistory(String id, String entry) {
        Patient patient = getPatient(id);
        patient.addMedicalHistory(entry);
        return patient;
    }

    /**
     * Removes a patient. Callers should first check with
     * {@link AppointmentService#ensureCanBeDeleted(String)} that no appointments refer to them.
     *
     * @param id the patient ID
     * @return the removed patient
     */
    public synchronized Patient removePatient(String id) {
        Patient patient = getPatient(id);
        store.remove(patient.getId());
        return patient;
    }

    /** @return the number of patients */
    public int count() {
        return store.size();
    }

    private void ensurePhoneUnique(String phone, String ownId) {
        store.stream()
                .filter(p -> p.getPhone().equals(phone) && !p.getId().equals(ownId))
                .findFirst()
                .ifPresent(p -> {
                    throw new InvalidDataException("Phone number " + phone + " is already registered to patient " + p.getId());
                });
    }
}
