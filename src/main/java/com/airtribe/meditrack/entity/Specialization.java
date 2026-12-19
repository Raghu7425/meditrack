package com.airtribe.meditrack.entity;

import com.airtribe.meditrack.exception.InvalidDataException;

import java.util.Locale;

/**
 * Medical specializations offered by the clinic. Enums give type safety (no misspelt strings)
 * and can carry data and behaviour, here a display name and a lenient parser.
 */
public enum Specialization {
    /** General physician. */
    GENERAL_MEDICINE("General Medicine"),
    /** Heart and blood vessels. */
    CARDIOLOGY("Cardiology"),
    /** Skin, hair and nails. */
    DERMATOLOGY("Dermatology"),
    /** Brain and nerves. */
    NEUROLOGY("Neurology"),
    /** Bones, joints and muscles. */
    ORTHOPEDICS("Orthopedics"),
    /** Children. */
    PEDIATRICS("Pediatrics"),
    /** Ear, nose and throat. */
    ENT("ENT"),
    /** Women's health. */
    GYNECOLOGY("Gynecology");

    private final String displayName;

    Specialization(String displayName) {
        this.displayName = displayName;
    }

    /** @return the human-readable name */
    public String getDisplayName() {
        return displayName;
    }

    /**
     * Parses a specialization from its menu number (1-based), constant name or display name,
     * ignoring case: {@code "2"}, {@code "cardiology"} and {@code "CARDIOLOGY"} all work.
     *
     * @param value the text to parse
     * @return the specialization
     * @throws InvalidDataException if nothing matches
     */
    public static Specialization fromString(String value) {
        if (value == null || value.isBlank()) {
            throw new InvalidDataException("Specialization must not be empty");
        }
        String text = value.trim();
        if (text.matches("\\d{1,2}")) {
            int index = Integer.parseInt(text);
            if (index >= 1 && index <= values().length) {
                return values()[index - 1];
            }
        }
        String constantName = text.toUpperCase(Locale.ROOT).replace(' ', '_');
        for (Specialization specialization : values()) {
            if (specialization.name().equals(constantName) || specialization.displayName.equalsIgnoreCase(text)) {
                return specialization;
            }
        }
        throw new InvalidDataException("Unknown specialization '" + text + "'");
    }

    @Override
    public String toString() {
        return displayName;
    }
}
