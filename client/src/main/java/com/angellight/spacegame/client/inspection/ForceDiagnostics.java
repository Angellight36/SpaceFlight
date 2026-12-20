package com.angellight.spacegame.client.inspection;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.physics.GravitySolver;
import com.angellight.spacegame.snapshot.BodyReference;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.EntityIdentity;
import com.angellight.spacegame.snapshot.ForceBreakdownSnapshot;
import com.angellight.spacegame.snapshot.ForceBreakdownSnapshot.Contribution;
import com.angellight.spacegame.snapshot.ForceBreakdownSnapshot.Kind;
import com.angellight.spacegame.snapshot.ForceBreakdownSnapshot.Origin;
import com.angellight.spacegame.snapshot.ForceBreakdownSnapshot.Projections;
import com.angellight.spacegame.snapshot.ForceSampleSnapshot;
import com.angellight.spacegame.snapshot.InspectionSnapshot;
import com.angellight.spacegame.snapshot.PhysicsSnapshot;
import com.angellight.spacegame.snapshot.SnapshotVector;

/** Pure O(N) reconstruction for one selected pair from one frozen publication; never reads or changes live physics. */
public final class ForceDiagnostics {
    private ForceDiagnostics() {
    }

    /**
     * Uses matching final-preparation inputs when available, otherwise the published
     * state with no inferred recorded-force residual. Summation and pair ordering
     * match GravitySolver. There are at most 2(N-1) pair checks, not a system-wide solve.
     *
     * @param publication complete frozen entity publication containing the forces and possible reference bodies
     * @param inspected observation that supplies the selected entity and reference frame
     * @return reconstructed and recorded force contributions, with available acceleration projections
     */
    public static ForceBreakdownSnapshot calculate(List<EntitySnapshot> publication, EntitySnapshot inspected) {
        int observedIndex = find(publication, inspected.identity().id());
        InspectionSnapshot selection = inspected.component(InspectionSnapshot.class).orElse(null);
        BodyReference reference = null;
        if (selection != null) {
            reference = selection.reference().orElse(null);
        }
        else if (inspected.nearestOrbit().isPresent()) {
            reference = inspected.nearestOrbit().orElseThrow().reference();
        }
        int referenceIndex = reference == null ? -1 : find(publication, reference.identity().id());
        boolean prepared = true;
        double sampleSeconds = 0;
        for (int index = 0; index < publication.size(); index++) {
            EntitySnapshot entity = publication.get(index);
            if (!entity.context().equals(inspected.context())) {
                throw new IllegalArgumentException("Diagnostics require one consistent publication");
            }
            ForceSampleSnapshot sample = entity.component(ForceSampleSnapshot.class).orElse(null);
            if (sample == null) {
                prepared = false;
            }
            else if (index == 0) {
                sampleSeconds = sample.simulationSeconds();
            }
            else if (sample.simulationSeconds() != sampleSeconds) {
                prepared = false;
            }
        }
        if (!prepared) {
            sampleSeconds = inspected.context().simulationSeconds();
        }
        List<ForceSampleSnapshot> states = new ArrayList<>();
        for (EntitySnapshot entity : publication) {
            PhysicsSnapshot physics = entity.physics();
            states.add(prepared ? entity.component(ForceSampleSnapshot.class).orElseThrow() : new ForceSampleSnapshot(sampleSeconds, physics.mass(), physics.gravitationalMass(), physics.position(), physics.velocity(), physics.appliedForce(), physics.torque(), SnapshotVector.ZERO));
        }
        ForceSampleSnapshot observed = states.get(observedIndex);
        ForceSampleSnapshot relative = referenceIndex < 0 ? null : states.get(referenceIndex);
        Basis basis = new Basis(observed, relative, referenceIndex >= 0 && referenceIndex != observedIndex);
        List<Contribution> rows = new ArrayList<>();
        SnapshotVector gravityObserved = SnapshotVector.ZERO;
        SnapshotVector gravityReference = SnapshotVector.ZERO;
        SnapshotVector centralObserved = SnapshotVector.ZERO;
        SnapshotVector centralReference = SnapshotVector.ZERO;
        SnapshotVector externalObserved = SnapshotVector.ZERO;
        SnapshotVector externalReference = SnapshotVector.ZERO;
        Vec3 scratch = new Vec3(0, 0, 0);
        int evaluations = 0;
        for (int index = 0; index < publication.size(); index++) {
            if (index == observedIndex && referenceIndex < 0) {
                continue;
            } // no self-gravity in a universe frame
            SnapshotVector onObserved = force(states, observedIndex, index, scratch);
            SnapshotVector onReference = referenceIndex < 0 ? SnapshotVector.ZERO : referenceIndex == observedIndex ? onObserved : force(states, referenceIndex, index, scratch);
            if (index != observedIndex) {
                evaluations++;
            }
            if (referenceIndex >= 0 && referenceIndex != observedIndex && index != referenceIndex) {
                evaluations++;
            }
            Kind kind = index == referenceIndex ? Kind.REFERENCE_GRAVITY : referenceIndex >= 0 && index == observedIndex ? Kind.OBSERVED_BACKREACTION : Kind.EXTERNAL_GRAVITY;
            EntitySnapshot source = publication.get(index);
            rows.add(contribution(source.identity().name(), Optional.of(source.identity()), kind, Origin.RECONSTRUCTED, onObserved, onReference, observed, relative, basis));
            gravityObserved = add(gravityObserved, onObserved);
            gravityReference = add(gravityReference, onReference);
            if (kind == Kind.REFERENCE_GRAVITY || kind == Kind.OBSERVED_BACKREACTION) {
                centralObserved = add(centralObserved, onObserved);
                centralReference = add(centralReference, onReference);
            } else {
                externalObserved = add(externalObserved, onObserved);
                externalReference = add(externalReference, onReference);
            }
        }
        Optional<Contribution> recorded = Optional.empty();
        if (prepared) {
            SnapshotVector referenceForce = relative == null ? SnapshotVector.ZERO : relative.force();
            SnapshotVector referencePropulsion = relative == null ? SnapshotVector.ZERO : relative.propulsion();
            rows.add(contribution("Propulsion", Optional.empty(), Kind.PROPULSION, Origin.RECORDED, observed.propulsion(), referencePropulsion, observed, relative, basis));
            SnapshotVector otherObserved = subtract(subtract(observed.force(), gravityObserved), observed.propulsion());
            SnapshotVector otherReference = subtract(subtract(referenceForce, gravityReference), referencePropulsion);
            rows.add(contribution("Other prepared force / rounding residual", Optional.empty(), Kind.OTHER_APPLIED, Origin.INFERRED_RESIDUAL, otherObserved, otherReference, observed, relative, basis));
            recorded = Optional.of(contribution("Recorded total before rigid impulses", Optional.empty(), Kind.SUMMARY, Origin.RECORDED, observed.force(), referenceForce, observed, relative, basis));
        }
        Contribution totalGravity = contribution("Total reconstructed gravity", Optional.empty(), Kind.SUMMARY, Origin.RECONSTRUCTED, gravityObserved, gravityReference, observed, relative, basis);
        Contribution central = contribution("Central pair (reference + backreaction)", Optional.empty(), Kind.SUMMARY, Origin.RECONSTRUCTED, centralObserved, centralReference, observed, relative, basis);
        Contribution external = contribution("External gravitational perturbations", Optional.empty(), Kind.SUMMARY, Origin.RECONSTRUCTED, externalObserved, externalReference, observed, relative, basis);
        Contribution noncentral = external;
        if (prepared) {
            SnapshotVector otherObserved = subtract(observed.force(), centralObserved);
            SnapshotVector otherReference = relative == null ? SnapshotVector.ZERO : subtract(relative.force(), centralReference);
            noncentral = contribution("Noncentral total (gravity + applied)", Optional.empty(), Kind.SUMMARY, Origin.INFERRED_RESIDUAL, otherObserved, otherReference, observed, relative, basis);
        }
        return new ForceBreakdownSnapshot(inspected.context(), inspected.identity(), Optional.ofNullable(reference == null ? null : reference.identity()), sampleSeconds, prepared, rows, totalGravity, central, external, noncentral, recorded, evaluations);
    }

    /** Resolves a persistent entity ID within the one-publication input list. */
    private static int find(List<EntitySnapshot> entities, long identity) {
        for (int index = 0; index < entities.size(); index++) if (entities.get(index).identity().id() == identity) {
            return index;
        }
        throw new IllegalArgumentException("Selected body is not in the publication: " + identity);
    }

    /** Reconstructs one equal-and-opposite gravitational pair using registry-compatible pair order. */
    private static SnapshotVector force(List<ForceSampleSnapshot> states, int targetIndex, int sourceIndex, Vec3 scratch) {
        if (targetIndex == sourceIndex) {
            return SnapshotVector.ZERO;
        }
        // Preserve registry pair order, including floating-point mass multiplication order.
        int a = Math.min(targetIndex, sourceIndex);
        int b = Math.max(targetIndex, sourceIndex);
        ForceSampleSnapshot first = states.get(a);
        ForceSampleSnapshot second = states.get(b);
        GravitySolver.calculateForce(first.gravitationalMass(), second.gravitationalMass(), second.position().x() - first.position().x(), second.position().y() - first.position().y(), second.position().z() - first.position().z(), scratch);
        double sign = targetIndex == a ? 1 : -1;
        return new SnapshotVector(sign * scratch.x, sign * scratch.y, sign * scratch.z);
    }

    /** Converts force contributions to inertial acceleration and projects them into the selected axes. */
    private static Contribution contribution(String label, Optional<EntityIdentity> source, Kind kind, Origin origin, SnapshotVector forceObserved, SnapshotVector forceReference, ForceSampleSnapshot observed, ForceSampleSnapshot reference, Basis basis) {
        SnapshotVector accelerationObserved = divide(forceObserved, observed.mass());
        SnapshotVector accelerationReference = reference == null ? SnapshotVector.ZERO : divide(forceReference, reference.mass());
        SnapshotVector difference = subtract(accelerationObserved, accelerationReference);
        return new Contribution(label, source, kind, origin, forceObserved, forceReference, accelerationObserved, accelerationReference, difference, basis.project(difference));
    }

    /** Adds immutable diagnostic vectors without borrowing a live simulation vector. */
    private static SnapshotVector add(SnapshotVector a, SnapshotVector b) {
        return new SnapshotVector(a.x() + b.x(), a.y() + b.y(), a.z() + b.z());
    }

    /** Subtracts immutable diagnostic vectors component by component. */
    private static SnapshotVector subtract(SnapshotVector a, SnapshotVector b) {
        return new SnapshotVector(a.x() - b.x(), a.y() - b.y(), a.z() - b.z());
    }

    /** Converts force to acceleration using inertial mass. */
    private static SnapshotVector divide(SnapshotVector vector, double mass) {
        return new SnapshotVector(vector.x() / mass, vector.y() / mass, vector.z() / mass);
    }

    private static final class Basis {
        private final SnapshotVector radial;
        private final SnapshotVector velocity;

        /** Captures radial and velocity axes from the same prepared-force sample. */
        private Basis(ForceSampleSnapshot observed, ForceSampleSnapshot reference, boolean orbitalReference) {
            SnapshotVector position = reference == null ? observed.position() : subtract(observed.position(), reference.position());
            radial = orbitalReference ? unit(position) : null;
            velocity = unit(reference == null ? observed.velocity() : subtract(observed.velocity(), reference.velocity()));
        }

        /** Projects acceleration onto radial, tangential, and along-velocity directions when defined. */
        private Projections project(SnapshotVector acceleration) {
            OptionalDouble radialValue = radial == null ? OptionalDouble.empty() : finite(acceleration.dot(radial));
            OptionalDouble tangent = radial == null || velocity == null ? OptionalDouble.empty() : tangential(acceleration, radial, velocity);
            OptionalDouble along = velocity == null ? OptionalDouble.empty() : finite(acceleration.dot(velocity));
            return new Projections(radialValue, tangent, along);
        }

        private static OptionalDouble tangential(SnapshotVector acceleration, SnapshotVector radial, SnapshotVector velocity) {
            double dot = velocity.dot(radial);
            SnapshotVector tangent = subtract(velocity, new SnapshotVector(radial.x() * dot, radial.y() * dot, radial.z() * dot));
            double length = tangent.length();
            return length > 1e-12 ? finite(acceleration.dot(tangent) / length) : OptionalDouble.empty();
        }

        /** Returns a normalized finite direction or null for a degenerate vector. */
        private static SnapshotVector unit(SnapshotVector value) {
            double length = value.length();
            return length > 0 && Double.isFinite(length) ? divide(value, length) : null;
        }

        /** Omits non-finite projection values from the immutable diagnostic result. */
        private static OptionalDouble finite(double value) {
            return Double.isFinite(value) ? OptionalDouble.of(value) : OptionalDouble.empty();
        }
    }
}
