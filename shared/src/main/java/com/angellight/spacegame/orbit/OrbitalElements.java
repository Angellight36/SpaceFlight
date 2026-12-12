package com.angellight.spacegame.orbit;

import java.util.OptionalDouble;
import com.angellight.spacegame.snapshot.SnapshotVector;

/**
 * Finite osculating elements in SI units. Energy is specific relative orbital
 * energy (J/kg); angular momentum is specific signed angular momentum (m²/s).
 * Parabolas have no finite semi-major axis or apoapsis. Circular periapsis
 * direction is a stable display convention, not a uniquely defined apsis.
 *
 * @param specificEnergy relative two-body orbital energy per unit reduced mass, in J/kg
 * @param eccentricityVector dimensionless vector pointing toward periapsis for a noncircular orbit
 * @param eccentricity magnitude of the eccentricity vector
 * @param semiLatusRectum conic semi-latus rectum in meters
 * @param semiMajorAxis signed semi-major axis in meters when finite and defined
 * @param periapsis minimum center-to-center conic radius in meters
 * @param apoapsis maximum conic radius in meters for a bound orbit
 * @param periapsisAltitude periapsis radius minus the combined clearance radius in meters
 * @param apoapsisAltitude apoapsis radius minus the combined clearance radius in meters, when apoapsis is defined
 * @param angularMomentum signed specific angular momentum about the reference, in m²/s
 * @param periapsisDirection unit direction used as the conic's polar reference
 * @param bound whether the conic is closed
 */
public record OrbitalElements(double specificEnergy, SnapshotVector eccentricityVector, double eccentricity, double semiLatusRectum, OptionalDouble semiMajorAxis, double periapsis, OptionalDouble apoapsis, double periapsisAltitude, OptionalDouble apoapsisAltitude, double angularMomentum, SnapshotVector periapsisDirection, boolean bound) {
}
