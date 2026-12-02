package com.angellight.spacegame.snapshot;

import java.util.OptionalDouble;
import com.angellight.spacegame.orbit.OrbitPrediction;

/** Prediction relative to one immutable celestial reference; energy in joules uses the pair's reduced inertial mass. */
public record OrbitSnapshot(BodyReference reference, OptionalDouble surfaceSeparation, OptionalDouble orbitalEnergy, OrbitPrediction prediction) {
}
