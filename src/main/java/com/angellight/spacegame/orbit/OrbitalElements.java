package com.angellight.spacegame.orbit;

import java.util.OptionalDouble;
import com.angellight.spacegame.snapshot.SnapshotVector;

/**
 * Finite osculating elements in SI units. Energy is specific relative orbital
 * energy (J/kg); angular momentum is specific signed angular momentum (m²/s).
 * Parabolas have no finite semi-major axis or apoapsis. Circular periapsis
 * direction is a stable display convention, not a uniquely defined apsis.
 */
public record OrbitalElements(double specificEnergy, SnapshotVector eccentricityVector, double eccentricity, double semiLatusRectum, OptionalDouble semiMajorAxis, double periapsis, OptionalDouble apoapsis, double periapsisAltitude, OptionalDouble apoapsisAltitude, double angularMomentum, SnapshotVector periapsisDirection, boolean bound) {
}
