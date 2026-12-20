package com.angellight.spacegame.client.inspection;

import java.util.Locale;
import java.util.Optional;
import java.util.OptionalDouble;

import com.angellight.spacegame.navigation.NavigationReadout;
import com.angellight.spacegame.snapshot.SnapshotVector;

/** Formats measured relative motion and explicitly approximate navigation predictions. */
final class NavigationText {
    private NavigationText() { }

    /** Formats snapshot-relative motion and the readout's approximate navigation estimates. */
    static String format(NavigationReadout value) {
        StringBuilder text = new StringBuilder("\n\nNAVIGATION (snapshot measurements / constant-velocity estimates)\n");
        text.append("Universe inertial velocity m/s (X/Y/Z): ").append(vector(value.universeVelocity())).append('\n');
        text.append("Reference-relative inertial velocity m/s (X/Y/Z): ").append(vector(value.targetRelativeInertialVelocity())).append('\n');
        text.append("Reference-surface velocity m/s (X/Y/Z): ").append(vector(value.targetSurfaceRelativeVelocity())).append('\n');
        text.append("Inertial radial/tangential m/s: ").append(number(value.inertialRadialVelocity())).append(" / ").append(number(value.inertialTangentialVelocity())).append('\n');
        text.append("Surface-relative radial/tangential m/s: ").append(number(value.surfaceRadialVelocity())).append(" / ").append(number(value.surfaceTangentialVelocity())).append('\n');
        text.append("Center distance m: ").append(number(value.distance())).append('\n');
        text.append("Surface clearance m: ").append(number(value.surfaceClearance())).append('\n');
        text.append("Selected relative speed m/s: ").append(number(value.relativeSpeed())).append('\n');
        text.append("Selected radial m/s (+ outward): ").append(number(value.radialVelocity())).append('\n');
        text.append("Closing m/s (+ approaching): ").append(number(value.closingSpeed())).append('\n');
        text.append("Selected tangential m/s (magnitude): ").append(number(value.tangentialVelocity())).append('\n');
        text.append("CPA time s: ").append(number(value.timeToClosestApproach())).append(" | distance m: ").append(number(value.closestApproachDistance())).append('\n');
        text.append("Target-surface intersection time s: ").append(number(value.timeToSurfaceIntersection())).append('\n');
        text.append("Ideal brake distance m: ").append(number(value.idealBrakingDistance())).append(" | time s: ").append(number(value.idealBrakingTime())).append('\n');
        text.append("Turn-and-brake estimate m: ").append(number(value.turnAndBrakeDistance())).append(" (no thrust while turning; gravity and target acceleration ignored)\n");
        if (value.brakingWarning()) {
            text.append("WARNING: predicted turn-and-brake distance reaches current surface clearance.\n");
        }
        return text.toString();
    }

    private static String number(OptionalDouble value) {
        return value.isPresent() && Double.isFinite(value.getAsDouble()) ? String.format(Locale.ROOT, "%+.6g", value.getAsDouble()) : "N/A";
    }

    /** Formats a measured X/Y/Z vector, keeping a missing reference visibly unavailable. */
    private static String vector(Optional<SnapshotVector> value) {
        if (value.isEmpty() || !value.get().isFinite()) {
            return "N/A";
        }
        SnapshotVector vector = value.get();
        return String.format(Locale.ROOT, "(%+.6g, %+.6g, %+.6g)", vector.x(), vector.y(), vector.z());
    }

    /** Formats the always-available absolute inertial velocity vector. */
    private static String vector(SnapshotVector vector) {
        if (!vector.isFinite()) {
            return "N/A";
        }
        return String.format(Locale.ROOT, "(%+.6g, %+.6g, %+.6g)", vector.x(), vector.y(), vector.z());
    }
}
