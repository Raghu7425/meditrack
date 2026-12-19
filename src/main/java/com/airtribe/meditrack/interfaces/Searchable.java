package com.airtribe.meditrack.interfaces;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Contract for services that support free-text search.
 *
 * <p>Shows interface features beyond abstract methods: {@code default} methods built on top of
 * the abstract one, and a {@code static} helper shared by all implementations.</p>
 *
 * @param <T> the type of element being searched
 */
public interface Searchable<T> {

    /**
     * Returns every element matching the keyword (case-insensitive).
     *
     * @param keyword text to look for; a blank keyword returns everything
     * @return matching elements, never {@code null}
     */
    List<T> search(String keyword);

    /**
     * Returns the first match, if any.
     *
     * @param keyword text to look for
     * @return the first matching element
     */
    default Optional<T> searchFirst(String keyword) {
        return search(keyword).stream().findFirst();
    }

    /**
     * Tells whether at least one element matches.
     *
     * @param keyword text to look for
     * @return {@code true} if something matched
     */
    default boolean hasMatch(String keyword) {
        return !search(keyword).isEmpty();
    }

    /**
     * Case-insensitive "contains" check used by implementations.
     *
     * @param text    the text to search in (may be {@code null})
     * @param keyword the keyword (may be {@code null})
     * @return {@code true} if {@code text} contains {@code keyword}
     */
    static boolean matches(String text, String keyword) {
        if (text == null || keyword == null) {
            return false;
        }
        return text.toLowerCase(Locale.ROOT).contains(keyword.trim().toLowerCase(Locale.ROOT));
    }
}
