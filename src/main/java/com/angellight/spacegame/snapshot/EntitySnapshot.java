package com.angellight.spacegame.snapshot;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable component composition for one outer update; orbital references are ordered by nearest surface.
 *
 * @param identity persistent entity identity and display name
 * @param context shared simulation time, environment and update metadata for the publication
 * @param components immutable components keyed by their type, including a required physics component
 * @param orbits copied predictions ordered by nearest celestial surface
 */
public record EntitySnapshot(EntityIdentity identity, SnapshotContext context, Map<Class<? extends SnapshotComponent>, SnapshotComponent> components, List<OrbitSnapshot> orbits) {
    /**
     * Builds an immutable publication entry and validates its component index.
     *
     * @param identity persistent entity identity and display name
     * @param context shared simulation time, environment and update metadata for the publication
     * @param components immutable components keyed by their type, including a required physics component
     * @param orbits copied predictions ordered by nearest celestial surface
     * @throws IllegalArgumentException if a component fails its declared type or the required physics component is
     *     absent
     */
    public EntitySnapshot {
        Objects.requireNonNull(identity, "identity");
        Objects.requireNonNull(context, "context");
        components = Map.copyOf(components);
        orbits = List.copyOf(orbits);
        for (var entry : components.entrySet()) {
            if (!entry.getKey().isInstance(entry.getValue())) {
                throw new IllegalArgumentException("Component key does not match its value");
            }
        }
        if (!components.containsKey(PhysicsSnapshot.class)) {
            throw new IllegalArgumentException("An entity snapshot requires physical state");
        }
    }

    /**
     * Returns the immutable component for a type when this entity has one.
     *
     * @param <T> observable component type
     * @param type component class used to look up and safely cast the frozen value
     * @return component of the requested type, or an empty optional when absent
     */
    public <T extends SnapshotComponent> Optional<T> component(Class<T> type) {
        return Optional.ofNullable(type.cast(components.get(type)));
    }

    /** {@return the required physical state captured for this entity} */
    public PhysicsSnapshot physics() {
        return component(PhysicsSnapshot.class).orElseThrow();
    }

    /** {@return the orbit relative to the nearest celestial surface, if one is available} */
    public Optional<OrbitSnapshot> nearestOrbit() {
        return orbits.isEmpty() ? Optional.empty() : Optional.of(orbits.get(0));
    }

    /**
     * Explicit inspection selection takes precedence, including an intentionally absent universe/self orbit.
     *
     * @return orbit from the explicit inspection selection, or the nearest orbit when no selection was published
     */
    public Optional<OrbitSnapshot> inspectedOrbit() {
        Optional<InspectionSnapshot> inspection = component(InspectionSnapshot.class);
        return inspection.isPresent() ? inspection.get().orbit() : nearestOrbit();
    }
}
