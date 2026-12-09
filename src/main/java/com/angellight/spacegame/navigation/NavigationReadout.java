package com.angellight.spacegame.navigation;

import java.util.Optional;
import java.util.OptionalDouble;

import com.angellight.spacegame.snapshot.SnapshotVector;

/**
 * Immutable navigation measurements and estimates for one snapshot. Velocity fields distinguish universe,
 * inertial-relative and rotating-surface-relative motion from the selected display representation.
 *
 * @param relativePosition displayed position in meters, relative to the target when selected or in universe
 *     coordinates
 * @param displayedVelocity requested velocity representation, in m/s
 * @param universeVelocity inertial velocity in universe axes, in m/s
 * @param targetRelativeInertialVelocity inertial velocity difference in universe axes, when a distinct reference
 *     exists
 * @param targetSurfaceRelativeVelocity inertial velocity difference minus rigid surface rotation, when a distinct
 *     reference exists
 * @param inertialRadialVelocity outward component of inertial relative velocity, when a radial axis exists
 * @param inertialTangentialVelocity counterclockwise tangential component of inertial relative velocity, when
 *     defined
 * @param surfaceRadialVelocity outward component of rotating-surface-relative velocity, when defined
 * @param surfaceTangentialVelocity counterclockwise tangential component of rotating-surface-relative velocity,
 *     when defined
 * @param distance center-to-center range in meters, when a reference exists
 * @param surfaceClearance signed range in meters minus the combined bounding radii, when available
 * @param relativeSpeed magnitude of the selected relative velocity, in m/s, when defined
 * @param radialVelocity selected outward speed in m/s, when defined
 * @param closingSpeed negative of the selected radial speed, in m/s, positive when approaching
 * @param tangentialVelocity selected counterclockwise tangential speed in m/s, when defined
 * @param timeToClosestApproach nonnegative constant-velocity time to closest approach, in seconds
 * @param closestApproachDistance predicted center distance at closest approach, in meters
 * @param timeToSurfaceIntersection projected straight-line time in seconds to the combined bounds, if a crossing
 *     is predicted
 * @param idealBrakingDistance stopping distance in meters assuming immediate alignment and full forward thrust
 * @param idealBrakingTime stopping time in seconds assuming immediate alignment and full forward thrust
 * @param turnAndBrakeDistance distance in meters including the estimated turn before braking
 * @param brakingWarning whether the ship is closing and its turn-and-brake distance reaches or exceeds remaining
 *     clearance
 */
public record NavigationReadout(SnapshotVector relativePosition, SnapshotVector displayedVelocity, SnapshotVector universeVelocity, Optional<SnapshotVector> targetRelativeInertialVelocity, Optional<SnapshotVector> targetSurfaceRelativeVelocity, OptionalDouble inertialRadialVelocity, OptionalDouble inertialTangentialVelocity, OptionalDouble surfaceRadialVelocity, OptionalDouble surfaceTangentialVelocity, OptionalDouble distance, OptionalDouble surfaceClearance, OptionalDouble relativeSpeed, OptionalDouble radialVelocity, OptionalDouble closingSpeed, OptionalDouble tangentialVelocity, OptionalDouble timeToClosestApproach, OptionalDouble closestApproachDistance, OptionalDouble timeToSurfaceIntersection, OptionalDouble idealBrakingDistance, OptionalDouble idealBrakingTime, OptionalDouble turnAndBrakeDistance, boolean brakingWarning) {
}
