package com.angellight.spacegame;

/** Immutable persistent identity value allocated by a state's IDGenerator. */
public final class ID {
    private final long value;

    /** Creates a value for an already allocated or restored nonnegative identity. */
    public ID(long value) {
        if (value < 0) {
            throw new IllegalArgumentException("ID value must be nonnegative");
        }
        this.value = value;
    }

    /** {@return the numeric representation used by existing save and network formats} */
    public long getValue() {
        return value;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ID id)) {
            return false;
        }
        return value == id.value;
    }

    @Override
    public int hashCode() {
        return Long.hashCode(value);
    }

    @Override
    public String toString() {
        return Long.toString(value);
    }
}
