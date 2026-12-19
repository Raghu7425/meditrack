package com.airtribe.meditrack.util;

import com.airtribe.meditrack.constants.Constants;

import java.util.Collection;
import java.util.Comparator;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Thread-safe generator of human-readable IDs such as {@code P001}, {@code D002}, {@code A010}.
 *
 * <p><b>Singleton</b> (initialization-on-demand holder idiom): the JVM initialises the nested
 * {@code Holder} class lazily and exactly once, which makes the singleton both lazy and
 * thread-safe without explicit locking. Each prefix has its own {@link AtomicInteger}, so
 * concurrent callers never receive the same ID.</p>
 */
public final class IdGenerator {

    /**
     * Orders IDs numerically ({@code P999} before {@code P1000}) rather than lexically:
     * shorter IDs first, then alphabetical.
     */
    public static final Comparator<String> ID_ORDER = Comparator.nullsLast(
            Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder()));

    private final ConcurrentMap<String, AtomicInteger> counters = new ConcurrentHashMap<>();

    private IdGenerator() {
    }

    private static final class Holder {
        private static final IdGenerator INSTANCE = new IdGenerator();
    }

    /**
     * Returns the single shared instance.
     *
     * @return the generator
     */
    public static IdGenerator getInstance() {
        return Holder.INSTANCE;
    }

    /**
     * Returns the next ID for the prefix, e.g. {@code nextId("P")} returns {@code P001}, then {@code P002}.
     *
     * @param prefix the ID prefix
     * @return a new, unique ID
     */
    public String nextId(String prefix) {
        String key = Validator.requireNonBlank(prefix, "ID prefix");
        int next = counters.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
        return key + String.format("%0" + Constants.ID_NUMBER_WIDTH + "d", next);
    }

    /** @return a new patient ID */
    public String nextPatientId() {
        return nextId(Constants.PATIENT_ID_PREFIX);
    }

    /** @return a new doctor ID */
    public String nextDoctorId() {
        return nextId(Constants.DOCTOR_ID_PREFIX);
    }

    /** @return a new appointment ID */
    public String nextAppointmentId() {
        return nextId(Constants.APPOINTMENT_ID_PREFIX);
    }

    /** @return a new bill ID */
    public String nextBillId() {
        return nextId(Constants.BILL_ID_PREFIX);
    }

    /**
     * Moves the counter for {@code prefix} past the highest existing ID so IDs generated after
     * loading saved data never collide with loaded ones. The counter never moves backwards.
     *
     * @param prefix      the ID prefix
     * @param existingIds IDs already in use
     */
    public void syncWith(String prefix, Collection<String> existingIds) {
        int highest = existingIds.stream()
                .filter(Objects::nonNull)
                .filter(id -> id.startsWith(prefix))
                .map(id -> id.substring(prefix.length()))
                .filter(number -> number.matches("\\d{1,9}"))
                .mapToInt(Integer::parseInt)
                .max()
                .orElse(0);
        counters.computeIfAbsent(prefix, k -> new AtomicInteger()).accumulateAndGet(highest, Math::max);
    }

    /**
     * Returns the last number handed out for the prefix (0 if none yet).
     *
     * @param prefix the ID prefix
     * @return the current counter value
     */
    public int currentValue(String prefix) {
        AtomicInteger counter = counters.get(prefix);
        return counter == null ? 0 : counter.get();
    }

    /** Resets every counter; intended for tests. */
    public void reset() {
        counters.clear();
    }
}
