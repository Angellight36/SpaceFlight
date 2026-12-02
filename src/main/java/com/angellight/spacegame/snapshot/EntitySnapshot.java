package com.angellight.spacegame.snapshot;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Immutable component composition for one outer update; orbital references are ordered by nearest surface. */
public record EntitySnapshot(EntityIdentity identity, SnapshotContext context, Map<Class<? extends SnapshotComponent>, SnapshotComponent> components, List<OrbitSnapshot> orbits) {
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

    public <T extends SnapshotComponent> Optional<T> component(Class<T> type) {
        return Optional.ofNullable(type.cast(components.get(type)));
    }

    public PhysicsSnapshot physics() {
        return component(PhysicsSnapshot.class).orElseThrow();
    }

    public Optional<OrbitSnapshot> nearestOrbit() {
        return orbits.isEmpty() ? Optional.empty() : Optional.of(orbits.get(0));
    }

    /** Explicit inspection selection takes precedence, including an intentionally absent universe/self orbit. */
    public Optional<OrbitSnapshot> inspectedOrbit() {
        Optional<InspectionSnapshot> inspection = component(InspectionSnapshot.class);
        return inspection.isPresent() ? inspection.get().orbit() : nearestOrbit();
    }
}
