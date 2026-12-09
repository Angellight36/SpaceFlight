package com.angellight.spacegame.snapshot;

import com.angellight.spacegame.world.CelestialBody;

/**
 * Frozen celestial metadata, retaining geometric radius when collision geometry is disabled.
 *
 * @param kind celestial classification used by inspection and rendering
 * @param radius nominal celestial surface radius in meters
 */
public record CelestialSnapshot(CelestialBody.Kind kind, double radius) implements SnapshotComponent {
}
