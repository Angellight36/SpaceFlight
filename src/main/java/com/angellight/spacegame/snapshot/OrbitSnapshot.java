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
 */
public record OrbitSnapshot(BodyReference reference, OptionalDouble surfaceSeparation, OptionalDouble orbitalEnergy, OrbitPrediction prediction) {
}
