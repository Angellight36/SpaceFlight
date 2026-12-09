package com.angellight.spacegame.snapshot;

import java.util.OptionalDouble;
import com.angellight.spacegame.orbit.OrbitPrediction;

/**
 * Prediction relative to an immutable reference. Current separation uses a signed
 * collider gap where shapes are available. Prediction uses a conservative bounding
 * radius because it does not predict future orientations. Energy uses reduced mass.
 * Prediction vectors and elements use the reference body's captured axes; velocity
 * is the inertial relative velocity, without rotating-frame surface subtraction.
 * Presentation must restore the captured reference pose before its camera transform.
 *
 * @param reference frozen celestial reference that supplies the origin, motion and orientation
 * @param surfaceSeparation present signed collider gap in meters, when available
 * @param orbitalEnergy two-body orbital energy in joules using reduced mass, when defined
 * @param prediction instantaneous two-body conic and state expressed in the captured reference's axes
 */
public record OrbitSnapshot(BodyReference reference, OptionalDouble surfaceSeparation, OptionalDouble orbitalEnergy, OrbitPrediction prediction) {
}
