package com.airtribe.meditrack.util;

import com.airtribe.meditrack.exception.InvalidDataException;
import com.airtribe.meditrack.interfaces.Identifiable;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Generic, thread-safe, in-memory repository keyed by ID.
 *
 * <p>The bounded type parameter {@code T extends Identifiable} lets one class store patients,
 * doctors, appointments and bills while still being able to read each item's ID. Backed by a
 * {@link ConcurrentHashMap}, so it can be used from several threads without external locking.
 * Lists returned to callers are sorted by ID and unmodifiable.</p>
 *
 * @param <T> the stored entity type
 */
public class DataStore<T extends Identifiable> {

    private final ConcurrentMap<String, T> items = new ConcurrentHashMap<>();
    private final String entityName;
    private final Comparator<T> idOrder = Comparator.comparing(Identifiable::getId, IdGenerator.ID_ORDER);

    /**
     * Creates an empty store.
     *
     * @param entityName name used in error messages, e.g. "Patient"
     */
    public DataStore(String entityName) {
        this.entityName = Validator.requireNonBlank(entityName, "Entity name");
    }

    /**
     * Adds a new item.
     *
     * @param item the item
     * @return the item
     * @throws InvalidDataException if an item with the same ID already exists
     */
    public T add(T item) {
        Validator.requireNonNull(item, entityName);
        T existing = items.putIfAbsent(item.getId(), item);
        if (existing != null) {
            throw new InvalidDataException(entityName + " with ID " + item.getId() + " already exists");
        }
        return item;
    }

    /**
     * Inserts or replaces an item.
     *
     * @param item the item
     * @return the item
     */
    public T save(T item) {
        Validator.requireNonNull(item, entityName);
        items.put(item.getId(), item);
        return item;
    }

    /**
     * Adds every item; stops at the first duplicate.
     *
     * @param newItems items to add (any subtype of {@code T})
     */
    public void addAll(Collection<? extends T> newItems) {
        newItems.forEach(this::add);
    }

    /**
     * Looks up an item.
     *
     * @param id the ID (may be {@code null})
     * @return the item, if present
     */
    public Optional<T> findById(String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(items.get(id));
    }

    /**
     * Returns all items sorted by ID.
     *
     * @return an unmodifiable list
     */
    public List<T> findAll() {
        return items.values().stream().sorted(idOrder).toList();
    }

    /**
     * Returns the items matching a predicate, sorted by ID.
     *
     * @param filter the condition
     * @return an unmodifiable list
     */
    public List<T> findAll(Predicate<? super T> filter) {
        return items.values().stream().filter(filter).sorted(idOrder).toList();
    }

    /**
     * Counts the items matching a predicate.
     *
     * @param filter the condition
     * @return the number of matches
     */
    public long count(Predicate<? super T> filter) {
        return items.values().stream().filter(filter).count();
    }

    /**
     * Removes an item.
     *
     * @param id the ID
     * @return {@code true} if something was removed
     */
    public boolean remove(String id) {
        return id != null && items.remove(id) != null;
    }

    /**
     * Tells whether an item with this ID exists.
     *
     * @param id the ID
     * @return {@code true} if present
     */
    public boolean contains(String id) {
        return id != null && items.containsKey(id);
    }

    /** @return the number of items */
    public int size() {
        return items.size();
    }

    /** @return {@code true} if empty */
    public boolean isEmpty() {
        return items.isEmpty();
    }

    /** Removes every item. */
    public void clear() {
        items.clear();
    }

    /** @return a stream over the items (unordered) */
    public Stream<T> stream() {
        return items.values().stream();
    }

    /** @return a snapshot of the IDs in use */
    public Set<String> ids() {
        return Set.copyOf(items.keySet());
    }

    /** @return the entity name used in messages */
    public String getEntityName() {
        return entityName;
    }
}
