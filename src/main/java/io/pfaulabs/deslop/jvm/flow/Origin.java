package io.pfaulabs.deslop.jvm.flow;

import java.util.Comparator;

/**
 * Where an object comes from.
 *
 * @param what the type of a new object, the key of a field or method, or the number of a parameter
 * @param method the key of the method that has the instruction
 * @param at the index of the instruction, or {@link Instruction#NONE} for a parameter
 */
public record Origin(Kind kind, String what, String method, int at) implements Comparable<Origin> {
    /** The kinds of places that objects come from. */
    public enum Kind {
        /** Created here. */
        NEW,
        /** Given by the caller. */
        PARAMETER,
        /** Taken from a field. */
        FIELD,
        /** Returned by a method that says nothing about it. */
        CALL,
        /** Created by a library as a collection that rejects changes. */
        IMMUTABLE,
        /** Created by a library as an empty collection that rejects only additions. */
        IMMUTABLE_EMPTY,
        /** Anything. */
        UNKNOWN
    }

    private static final Comparator<Origin> ORDER = Comparator.comparing(Origin::kind)
            .thenComparing(Origin::what)
            .thenComparing(Origin::method)
            .thenComparingInt(Origin::at);

    @Override
    public int compareTo(Origin other) {
        return ORDER.compare(this, other);
    }
}
