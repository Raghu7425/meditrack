package com.airtribe.meditrack.util;

import com.airtribe.meditrack.exception.InvalidDataException;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal RFC-4180 style CSV reader/writer.
 *
 * <p>Fields containing a comma, double quote or line break are quoted and embedded quotes are
 * doubled, so names such as {@code O'Brien, Jr.} survive a round trip. All streams are opened
 * with try-with-resources so files are always closed, even on error. Writes go to a temporary
 * file that is then moved over the target, so a crash mid-write never leaves a half-written
 * CSV behind.</p>
 */
public final class CSVUtil {

    private static final char DELIMITER = ',';
    private static final char QUOTE = '"';
    private static final char BOM = '﻿';

    private CSVUtil() {
        throw new AssertionError("CSVUtil must not be instantiated");
    }

    /**
     * Writes a header and rows to {@code file}, creating parent folders when needed.
     *
     * @param file   destination file
     * @param header column names
     * @param rows   data rows
     * @throws IOException if the file cannot be written
     */
    public static void write(Path file, String[] header, List<String[]> rows) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path temp = Files.createTempFile(parent, file.getFileName().toString(), ".tmp");
        try {
            try (BufferedWriter writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                writer.write(toLine(header));
                writer.newLine();
                for (String[] row : rows) {
                    writer.write(toLine(row));
                    writer.newLine();
                }
            }
            moveReplacing(temp, file);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /**
     * Reads every data row of {@code file}, skipping the header line and blank lines.
     *
     * @param file the CSV file
     * @return the rows; empty if the file does not exist
     * @throws IOException if the file exists but cannot be read
     */
    public static List<String[]> read(Path file) throws IOException {
        List<String[]> rows = new ArrayList<>();
        if (!Files.exists(file)) {
            return rows;
        }
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line = reader.readLine(); // header
            if (line == null) {
                return rows;
            }
            while ((line = reader.readLine()) != null) {
                if (!line.isBlank()) {
                    rows.add(parseLine(line));
                }
            }
        }
        return rows;
    }

    /**
     * Joins fields into one CSV line, escaping as needed.
     *
     * @param fields the fields
     * @return the CSV line (without line terminator)
     */
    public static String toLine(String[] fields) {
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) {
                line.append(DELIMITER);
            }
            line.append(escape(fields[i]));
        }
        return line.toString();
    }

    /**
     * Escapes one field: quotes it when it contains a delimiter, quote or line break.
     *
     * @param field the raw field ({@code null} becomes empty)
     * @return the escaped field
     */
    public static String escape(String field) {
        if (field == null) {
            return "";
        }
        boolean needsQuotes = field.indexOf(DELIMITER) >= 0 || field.indexOf(QUOTE) >= 0
                || field.indexOf('\n') >= 0 || field.indexOf('\r') >= 0;
        if (!needsQuotes) {
            return field;
        }
        return QUOTE + field.replace("\"", "\"\"") + QUOTE;
    }

    /**
     * Splits one CSV line into fields, honouring quotes and doubled quotes.
     *
     * @param line the line
     * @return the fields
     * @throws InvalidDataException if a quoted field is never closed
     */
    public static String[] parseLine(String line) {
        String text = (!line.isEmpty() && line.charAt(0) == BOM) ? line.substring(1) : line;
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inQuotes) {
                if (c == QUOTE) {
                    if (i + 1 < text.length() && text.charAt(i + 1) == QUOTE) {
                        current.append(QUOTE);
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    current.append(c);
                }
            } else if (c == QUOTE) {
                inQuotes = true;
            } else if (c == DELIMITER) {
                fields.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        if (inQuotes) {
            throw new InvalidDataException("Unterminated quoted field in CSV line: " + line);
        }
        fields.add(current.toString());
        return fields.toArray(new String[0]);
    }

    private static void moveReplacing(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
