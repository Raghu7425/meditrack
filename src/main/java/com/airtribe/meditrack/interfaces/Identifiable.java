package com.airtribe.meditrack.interfaces;

/**
 * Anything that has a unique, stable identifier. It is the upper bound of the generic
 * {@link com.airtribe.meditrack.util.DataStore DataStore&lt;T extends Identifiable&gt;}.
 */
public interface Identifiable {

    /**
     * Returns the unique identifier, e.g. {@code P001}.
     *
     * @return the identifier, never {@code null}
     */
    String getId();
}
