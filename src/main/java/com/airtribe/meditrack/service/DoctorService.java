package com.airtribe.meditrack.service;

import com.airtribe.meditrack.entity.Doctor;
import com.airtribe.meditrack.entity.Specialization;
import com.airtribe.meditrack.constants.Constants;
import com.airtribe.meditrack.exception.InvalidDataException;
import com.airtribe.meditrack.interfaces.Searchable;
import com.airtribe.meditrack.util.DataStore;
import com.airtribe.meditrack.util.IdGenerator;
import com.airtribe.meditrack.util.Validator;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Registers, finds, updates and removes doctors.
 */
public class DoctorService implements Searchable<Doctor> {

    private final DataStore<Doctor> store;
    private final IdGenerator idGenerator;

    /**
     * Creates the service with the shared ID generator.
     *
     * @param store where doctors are kept
     */
    public DoctorService(DataStore<Doctor> store) {
        this(store, IdGenerator.getInstance());
    }

    /**
     * Creates the service.
     *
     * @param store       where doctors are kept
     * @param idGenerator ID source
     */
    public DoctorService(DataStore<Doctor> store, IdGenerator idGenerator) {
        this.store = Validator.requireNonNull(store, "Doctor store");
        this.idGenerator = Validator.requireNonNull(idGenerator, "ID generator");
    }

    /**
     * Validates the details, assigns a new ID and stores the doctor.
     *
     * @param name              full name
     * @param age               age in years
     * @param phone             phone number (must be unique among doctors)
     * @param email             email, may be blank
     * @param specialization    specialization
     * @param consultationFee   fee per consultation
     * @param yearsOfExperience years in practice
     * @return the registered doctor
     */
    public synchronized Doctor registerDoctor(String name, int age, String phone, String email,
                                              Specialization specialization, BigDecimal consultationFee,
                                              int yearsOfExperience) {
        Validator.validateName(name);
        Validator.validateAge(age, Constants.MIN_DOCTOR_AGE);
        String cleanPhone = Validator.validatePhone(phone);
        Validator.validateEmail(email);
        Validator.requireNonNull(specialization, "Specialization");
        Validator.validateFee(consultationFee);
        Validator.validateExperience(yearsOfExperience, age);
        ensurePhoneUnique(cleanPhone, null);
        Doctor doctor = new Doctor(idGenerator.nextDoctorId(), name, age, cleanPhone, email,
                specialization, consultationFee, yearsOfExperience);
        return store.add(doctor);
    }

    /**
     * Looks up a doctor; the ID is matched case-insensitively.
     *
     * @param id the doctor ID
     * @return the doctor, if found
     */
    public Optional<Doctor> findById(String id) {
        return store.findById(Validator.normalizeId(id));
    }

    /**
     * Returns the doctor or fails with a clear message.
     *
     * @param id the doctor ID
     * @return the doctor
     * @throws InvalidDataException if no such doctor exists
     */
    public Doctor getDoctor(String id) {
        return findById(id).orElseThrow(() -> new InvalidDataException("No doctor found with ID '" + id + "'"));
    }

    /** @return all doctors sorted by ID */
    public List<Doctor> getAllDoctors() {
        return store.findAll();
    }

    /**
     * Free-text search over ID, name, phone, email and specialization.
     *
     * @param keyword text to look for; blank returns everyone
     * @return matching doctors sorted by ID
     */
    @Override
    public List<Doctor> search(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return getAllDoctors();
        }
        return store.findAll(d -> Searchable.matches(d.getId(), keyword) || Searchable.matches(d.getName(), keyword)
                || Searchable.matches(d.getPhone(), keyword) || Searchable.matches(d.getEmail(), keyword)
                || Searchable.matches(d.getSpecialization().getDisplayName(), keyword));
    }

    /**
     * Overload: doctors with the given specialization, most experienced first.
     *
     * @param specialization the specialization
     * @return matching doctors
     */
    public List<Doctor> search(Specialization specialization) {
        return store.stream()
                .filter(d -> d.getSpecialization() == specialization)
                .sorted(Comparator.comparingInt(Doctor::getYearsOfExperience).reversed().thenComparing(Doctor::getId))
                .toList();
    }

    /**
     * Doctors whose fee lies within {@code [min, max]}, cheapest first.
     *
     * @param min lowest fee (inclusive)
     * @param max highest fee (inclusive)
     * @return matching doctors
     */
    public List<Doctor> searchByFeeRange(BigDecimal min, BigDecimal max) {
        Validator.requireNonNull(min, "Minimum fee");
        Validator.requireNonNull(max, "Maximum fee");
        if (min.compareTo(max) > 0) {
            throw new InvalidDataException("Minimum fee must not exceed maximum fee");
        }
        return store.stream()
                .filter(d -> d.getConsultationFee().compareTo(min) >= 0 && d.getConsultationFee().compareTo(max) <= 0)
                .sorted(Comparator.comparing(Doctor::getConsultationFee).thenComparing(Doctor::getId))
                .toList();
    }

    /** @return all doctors, cheapest first */
    public List<Doctor> getDoctorsSortedByFee() {
        return store.stream()
                .sorted(Comparator.comparing(Doctor::getConsultationFee).thenComparing(Doctor::getId))
                .toList();
    }

    /**
     * Changes a doctor's consultation fee (only affects bills generated afterwards).
     *
     * @param id  the doctor ID
     * @param fee the new fee
     * @return the updated doctor
     */
    public Doctor updateConsultationFee(String id, BigDecimal fee) {
        Doctor doctor = getDoctor(id);
        doctor.setConsultationFee(fee);
        return doctor;
    }

    /**
     * Removes a doctor. Callers should first check with
     * {@link AppointmentService#ensureCanBeDeleted(String)} that no appointments refer to them.
     *
     * @param id the doctor ID
     * @return the removed doctor
     */
    public synchronized Doctor removeDoctor(String id) {
        Doctor doctor = getDoctor(id);
        store.remove(doctor.getId());
        return doctor;
    }

    /** @return the number of doctors */
    public int count() {
        return store.size();
    }

    private void ensurePhoneUnique(String phone, String ownId) {
        store.stream()
                .filter(d -> d.getPhone().equals(phone) && !d.getId().equals(ownId))
                .findFirst()
                .ifPresent(d -> {
                    throw new InvalidDataException("Phone number " + phone + " is already registered to doctor " + d.getId());
                });
    }
}
