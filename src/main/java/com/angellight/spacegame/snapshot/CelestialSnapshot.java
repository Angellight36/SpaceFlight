package com.angellight.spacegame.snapshot;

import com.angellight.spacegame.world.CelestialBody;

/** Frozen celestial metadata, retaining geometric radius when collision geometry is disabled. */
public record CelestialSnapshot(CelestialBody.Kind kind, double radius) implements SnapshotComponent {
}
