package com.angellight.spacegame;

/** Immutable object identity for independently referenced simulation objects; values and observations do not receive IDs. */
public interface Identification {

    /** {@return the same object ID for the object's entire lifetime, independently of registration or ownership} */
    ID getID();

    /** Validates all destinations before registering this object in any of them. */
    default void spawn(Registry<?>... registries) {
        java.util.Objects.requireNonNull(registries, "registries");
        for (Registry<?> registry : registries) {
            java.util.Objects.requireNonNull(registry, "registry").requireCompatible(this);
        }
        for (Registry<?> registry : registries) {
            registry.addChecked(this);
        }
    }
}
