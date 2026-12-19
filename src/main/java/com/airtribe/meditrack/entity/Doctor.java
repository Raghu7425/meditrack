package com.airtribe.meditrack.entity;

import com.airtribe.meditrack.constants.Constants;
import com.airtribe.meditrack.util.Validator;

import java.math.BigDecimal;

/**
 * A doctor working at the clinic. Inherits identity and contact details from {@link Person}
 * and adds a specialization, a consultation fee and years of experience.
 */
public class Doctor extends Person {

    private static final long serialVersionUID = 1L;

    private Specialization specialization;
    private BigDecimal consultationFee;
    private int yearsOfExperience;

    /**
     * Creates and validates a doctor.
     *
     * @param id                unique ID such as {@code D001}
     * @param name              full name
     * @param age               age in years (at least {@value Constants#MIN_DOCTOR_AGE})
     * @param phone             phone number
     * @param email             email address, may be blank
     * @param specialization    medical specialization
     * @param consultationFee   fee per consultation
     * @param yearsOfExperience years in practice
     */
    public Doctor(String id, String name, int age, String phone, String email,
                  Specialization specialization, BigDecimal consultationFee, int yearsOfExperience) {
        super(id, name, age, phone, email, Constants.MIN_DOCTOR_AGE);
        // Assign directly (not via setters) so no method call can observe a half-built object.
        this.specialization = Validator.requireNonNull(specialization, "Specialization");
        this.consultationFee = Validator.validateFee(consultationFee);
        this.yearsOfExperience = Validator.validateExperience(yearsOfExperience, age);
    }

    @Override
    public String getRole() {
        return "Doctor";
    }

    @Override
    protected String describeRoleDetails() {
        return String.format("%-16s | %s %9s | %2d yrs exp", specialization.getDisplayName(),
                Constants.CURRENCY, consultationFee.toPlainString(), yearsOfExperience);
    }

    /** @return the specialization */
    public Specialization getSpecialization() {
        return specialization;
    }

    /** @return the consultation fee (2 decimal places) */
    public BigDecimal getConsultationFee() {
        return consultationFee;
    }

    /** @return the years of experience */
    public int getYearsOfExperience() {
        return yearsOfExperience;
    }

    /** @param specialization the new specialization (required) */
    public final void setSpecialization(Specialization specialization) {
        this.specialization = Validator.requireNonNull(specialization, "Specialization");
    }

    /** @param consultationFee the new fee; must be positive and within the configured maximum */
    public final void setConsultationFee(BigDecimal consultationFee) {
        this.consultationFee = Validator.validateFee(consultationFee);
    }

    /** @param yearsOfExperience the new experience; must be plausible for the doctor's age */
    public final void setYearsOfExperience(int yearsOfExperience) {
        this.yearsOfExperience = Validator.validateExperience(yearsOfExperience, getAge());
    }

    /**
     * All fields are immutable (enum, {@link BigDecimal}, int), so the inherited shallow copy is
     * already safe; overriding only narrows the return type (covariant return).
     *
     * @return a copy of this doctor
     */
    @Override
    public Doctor clone() {
        return (Doctor) super.clone();
    }
}
