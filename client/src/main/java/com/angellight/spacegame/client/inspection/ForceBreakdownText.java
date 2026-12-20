package com.angellight.spacegame.client.inspection;

import java.util.Locale;
import java.util.OptionalDouble;
import com.angellight.spacegame.snapshot.ForceBreakdownSnapshot;
import com.angellight.spacegame.snapshot.ForceBreakdownSnapshot.Contribution;
import com.angellight.spacegame.snapshot.SnapshotVector;

/** Formats cached diagnostic values without rereading simulation state or rounding small perturbations to zero. */
final class ForceBreakdownText {
    private ForceBreakdownText() {
    }

    /** Formats a frozen force breakdown with its sample phase, reference, and per-source contributions. */
    static String format(ForceBreakdownSnapshot data) {
        StringBuilder text = new StringBuilder();
        text.append(data.observed().name()).append(" relative to ").append(data.reference().isPresent() ? data.reference().orElseThrow().name() : "Universe").append('\n');
        text.append(String.format(Locale.ROOT, "Update %d; sample t=%.9g s; published t=%.9g s\n", data.context().update(), data.sampleSimulationSeconds(), data.context().simulationSeconds()));
        text.append(data.preparedPhase() ? "Phase: final force preparation, before integration and rigid impulses.\n" : "Phase: published state; no aligned recorded force sample.\n");
        text.append("Gravity: instantaneous reconstruction, NOT source-force history.\n");
        text.append("Totals show prepared external forces; sustained contact forces and impact impulses are separate.\n");
        text.append("Axes: +radial outward; +tangent along relative motion; +along-v increases speed.\n");
        text.append("N/A = no valid direction (Universe/self/coincident/zero speed).\n\n");
        summary(text, data.centralGravity());
        summary(text, data.externalGravity());
        if (data.preparedPhase()) {
            summary(text, data.noncentralTotal());
        }
        summary(text, data.totalGravity());
        if (data.recordedTotal().isPresent()) {
            summary(text, data.recordedTotal().orElseThrow());
        }
        else {
            text.append("Recorded total / other applied forces: unavailable until a force sample exists.\n");
        }
        text.append("\nPER-SOURCE DETAILS\n");
        for (Contribution row : data.contributions()) {
            text.append('\n').append(row.label()).append(" [").append(row.kind()).append("]\n");
            text.append("  ").append(row.origin()).append('\n');
            vector(text, "F observed N", row.observedForce());
            vector(text, "F reference N", row.referenceForce());
            vector(text, "a observed m/s^2", row.observedAcceleration());
            vector(text, "a reference m/s^2", row.referenceAcceleration());
            vector(text, "delta a m/s^2", row.relativeAcceleration());
            projections(text, row);
        }
        text.append("\nOther prepared force is a residual, not individual force logging.\n");
        text.append("It can contain floating-point summation error.\n");
        text.append("Central gravity can change speed without changing two-body orbital energy.\n");
        text.append("The time-control HUD can be newer while paused.\n");
        return text.toString();
    }

    private static void summary(StringBuilder text, Contribution contribution) {
        text.append(contribution.label()).append(" [").append(contribution.origin()).append("]\n");
        vector(text, "delta a m/s^2", contribution.relativeAcceleration());
        projections(text, contribution);
    }

    private static void vector(StringBuilder text, String label, SnapshotVector vector) {
        text.append(String.format(Locale.ROOT, "  %-17s (%+.6e, %+.6e, %+.6e) |.|=%.6e\n", label, vector.x(), vector.y(), vector.z(), vector.length()));
    }

    private static void projections(StringBuilder text, Contribution contribution) {
        text.append("  radial=").append(number(contribution.projections().radial())).append("  tangent=").append(number(contribution.projections().tangential())).append("  along-v=").append(number(contribution.projections().alongVelocity())).append(" m/s^2\n");
    }

    private static String number(OptionalDouble value) {
        return value.isPresent() ? String.format(Locale.ROOT, "%+.6e", value.getAsDouble()) : "N/A";
    }
}
