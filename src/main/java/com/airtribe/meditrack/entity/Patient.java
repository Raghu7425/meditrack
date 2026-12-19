package com.airtribe.meditrack.entity;

import com.airtribe.meditrack.constants.Constants;
import com.airtribe.meditrack.util.Validator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A patient of the clinic, with a mutable medical history.
 *
 * <p>The history list is the reason this class overrides {@link #clone()} with a <b>deep
 * copy</b>: a shallow copy would share one list between the original and the copy, so adding
 * an entry to one would silently change the other. {@link #shallowCopy()} exists only to show
 * that difference in {@code TestRunner}.</p>
 */
public class Patient extends Person {

    private static final long serialVersionUID = 1L;

    /** Always an {@link ArrayList}; not final so {@link #clone()} can replace it with a copy. */
    @SuppressWarnings("serial")
    private List<String> medicalHistory;

    /**
     * Creates and validates a patient.
     *
     * @param id             unique ID such as {@code P001}
     * @param name           full name
     * @param age            age in years
     * @param phone          phone number
     * @param email          email address, may be blank
     * @param medicalHistory past conditions; may be {@code null} or empty
     */
    public Patient(String id, String name, int age, String phone, String email, List<String> medicalHistory) {
        super(id, name, age, phone, email, Constants.MIN_AGE);
        this.medicalHistory = new ArrayList<>();
        if (medicalHistory != null) {
            for (String entry : medicalHistory) {
                this.medicalHistory.add(Validator.validateMedicalHistoryEntry(entry));
            }
        }
    }

    /**
     * Creates a patient without medical history (constructor chaining with {@code this(...)}).
     *
     * @param id    unique ID
     * @param name  full name
     * @param age   age in years
     * @param phone phone number
     * @param email email address, may be blank
     */
    public Patient(String id, String name, int age, String phone, String email) {
        this(id, name, age, phone, email, List.of());
    }

    @Override
    public String getRole() {
        return "Patient";
    }

    @Override
    protected String describeRoleDetails() {
        String history = medicalHistory.isEmpty() ? "none" : String.join(", ", medicalHistory);
        return (isSeniorCitizen() ? "[Senior] " : "") + history;
    }

    /** @return {@code true} if the patient qualifies for the senior citizen discount */
    public boolean isSeniorCitizen() {
        return getAge() >= Constants.SENIOR_CITIZEN_AGE;
    }

    /** @return a read-only view of the medical history */
    public List<String> getMedicalHistory() {
        return Collections.unmodifiableList(medicalHistory);
    }

    /**
     * Adds an entry to the medical history.
     *
     * @param entry the condition, e.g. "Asthma"
     */
    public void addMedicalHistory(String entry) {
        medicalHistory.add(Validator.validateMedicalHistoryEntry(entry));
    }

    /**
     * Deep copy: the copy gets its own history list, so changes to one never affect the other.
     *
     * @return an independent copy
     */
    @Override
    public Patient clone() {
        Patient copy = (Patient) super.clone();
        copy.medicalHistory = new ArrayList<>(this.medicalHistory);
        return copy;
    }

    /**
     * Shallow copy, for demonstration only: the copy <em>shares</em> the history list.
     *
     * @return a copy sharing mutable state with this patient
     */
    public Patient shallowCopy() {
        return (Patient) super.clone();
    }
}
