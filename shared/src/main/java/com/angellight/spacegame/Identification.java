package com.angellight.spacegame;

/** Immutable object identity for independently referenced simulation objects; values and observations do not receive IDs. */
public interface Identification {

    /** {@return the same object ID for the object's entire lifetime, independently of registration or ownership} */
    long getID();
}
