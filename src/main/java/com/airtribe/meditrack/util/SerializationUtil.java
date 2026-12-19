package com.airtribe.meditrack.util;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InvalidClassException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Binary backup/restore using Java object serialization.
 *
 * <p>Deserializing untrusted bytes is a classic security hole, so {@link #deserialize} installs
 * an {@link ObjectInputFilter} that only allows MediTrack classes and the few JDK types they
 * contain (collections, {@code java.time}, {@code BigDecimal}); anything else is rejected
 * before it is instantiated.</p>
 */
public final class SerializationUtil {

    /** Allow-list used when reading a backup; {@code !*} rejects everything not listed. */
    public static final String FILTER_PATTERN =
            "maxdepth=50;com.airtribe.meditrack.**;java.lang.*;java.util.*;java.time.*;java.math.*;!*";

    private SerializationUtil() {
        throw new AssertionError("SerializationUtil must not be instantiated");
    }

    /**
     * Writes an object graph to a file, creating parent folders when needed.
     *
     * @param object the root object
     * @param file   destination file
     * @throws IOException if writing fails
     */
    public static void serialize(Serializable object, Path file) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        try (ObjectOutputStream out = new ObjectOutputStream(new BufferedOutputStream(Files.newOutputStream(file)))) {
            out.writeObject(object);
        }
    }

    /**
     * Reads an object graph written by {@link #serialize}.
     *
     * @param file the backup file
     * @param type the expected root type
     * @param <T>  the expected root type
     * @return the restored object
     * @throws IOException            if reading fails or a class is rejected by the filter
     * @throws ClassNotFoundException if a class in the stream is unknown
     */
    public static <T> T deserialize(Path file, Class<T> type) throws IOException, ClassNotFoundException {
        try (ObjectInputStream in = new ObjectInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            in.setObjectInputFilter(ObjectInputFilter.Config.createFilter(FILTER_PATTERN));
            Object object = in.readObject();
            if (!type.isInstance(object)) {
                throw new InvalidClassException("Expected " + type.getName() + " but found " + object.getClass().getName());
            }
            return type.cast(object);
        }
    }
}
