package com.airtribe.meditrack.entity;

import com.airtribe.meditrack.constants.Constants;
import com.airtribe.meditrack.interfaces.Identifiable;
import com.airtribe.meditrack.util.Validator;

import java.io.Serializable;
import java.util.Objects;

/**
 * Abstract base class for everyone the clinic knows: {@link Doctor}s and {@link Patient}s.
 *
 * <ul>
 *   <li><b>Encapsulation</b>: all fields are private; setters validate, so an instance can
 *       never hold an invalid name, age, phone or email.</li>
 *   <li><b>Abstraction</b>: {@link #getRole()} and {@link #describeRoleDetails()} are abstract;
 *       callers work with {@code Person} without knowing the concrete type.</li>
 *   <li><b>Template method</b>: {@link #toDisplayString()} is {@code final} and fixes the layout,
 *       subclasses only fill in their role-specific part.</li>
 *   <li><b>Cloning</b>: implements {@link Cloneable}; subclasses decide how deep to copy.</li>
 * </ul>
 */
public abstract class Person implements Identifiable, Serializable, Cloneable {

    private static final long serialVersionUID = 1L;

    private final String id;
    private final int minimumAge;
    private String name;
    private int age;
    private String phone;
    private String email;

    /**
     * Creates and validates a person.
     *
     * <p>Only {@code final} methods are called here, never overridable ones, so a subclass can
     * never run code against a half-built object (the "this-escape" problem).</p>
     *
     * @param id         unique ID such as {@code P001}
     * @param name       full name
     * @param age        age in years
     * @param phone      phone number
     * @param email      email address, may be blank
     * @param minimumAge youngest valid age for this kind of person
     */
    protected Person(String id, String name, int age, String phone, String email, int minimumAge) {
        this.id = Validator.validateId(id, "ID");
        this.minimumAge = minimumAge;
        setName(name);
        setAge(age);
        setPhone(phone);
        setEmail(email);
    }

    /**
     * Returns the role shown to users, e.g. "Doctor".
     *
     * @return the role name
     */
    public abstract String getRole();

    /**
     * Returns the role-specific part of {@link #toDisplayString()}.
     *
     * @return role-specific details
     */
    protected abstract String describeRoleDetails();

    /**
     * Youngest valid age for this kind of person ({@value Constants#MIN_DOCTOR_AGE} for doctors).
     *
     * @return the minimum age
     */
    public final int getMinimumAge() {
        return minimumAge;
    }

    /**
     * Template method: one table row with the common columns followed by role details.
     *
     * @return a single formatted line
     */
    public final String toDisplayString() {
        return String.format("%-5s | %-24s | %3d | %-14s | %s", id, name, age, phone, describeRoleDetails());
    }

    @Override
    public final String getId() {
        return id;
    }

    /** @return the full name */
    public final String getName() {
        return name;
    }

    /** @return the age in years */
    public final int getAge() {
        return age;
    }

    /** @return the phone number */
    public final String getPhone() {
        return phone;
    }

    /** @return the email address, or an empty string */
    public final String getEmail() {
        return email;
    }

    /** @param name the new, validated name */
    public final void setName(String name) {
        this.name = Validator.validateName(name);
    }

    /** @param age the new, validated age */
    public final void setAge(int age) {
        this.age = Validator.validateAge(age, minimumAge);
    }

    /** @param phone the new, validated phone number */
    public final void setPhone(String phone) {
        this.phone = Validator.validatePhone(phone);
    }

    /** @param email the new, validated email address (blank clears it) */
    public final void setEmail(String email) {
        this.email = Validator.validateEmail(email);
    }

    /**
     * Shallow copy via {@link Object#clone()}. All fields here are immutable ({@code String},
     * {@code int}), so a shallow copy is already independent; subclasses with mutable fields
     * must deep-copy them.
     *
     * @return a copy of this person
     */
    @Override
    public Person clone() {
        try {
            return (Person) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new AssertionError("Person implements Cloneable", e);
        }
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (other == null || getClass() != other.getClass()) {
            return false;
        }
        return id.equals(((Person) other).id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(getClass().getSimpleName(), id);
    }

    @Override
    public String toString() {
        return getRole() + "{id='" + id + "', name='" + name + "', age=" + age + "}";
    }
}
