package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.Registry;
import com.angellight.spacegame.collision.Collidable;
import com.angellight.spacegame.collision.CollisionDetector;
import com.angellight.spacegame.collision.CollisionPair;
import com.angellight.spacegame.collision.Contact;
import com.angellight.spacegame.construction.Component;
import com.angellight.spacegame.construction.Connection;
import com.angellight.spacegame.construction.ConstructionRegistry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Resolves requested impulses, collision impulses and geometric corrections with active point connections. */
public final class RigidBodyResponseSolver {
    private static final double VELOCITY_TOLERANCE = 1e-10;
    private static final double DISPLACEMENT_TOLERANCE = 1e-8;
    private static final double ACTIVE_SET_TOLERANCE = 1e-12;
    private static final int DEFAULT_MAXIMUM_DISPLACEMENT_ITERATIONS = 32;
    private static final int MAXIMUM_ACTIVE_SET_ITERATIONS = 512;

    private final ConstructionRegistry construction;
    private final Registry<PhysicalBody> physicalBodies;
    private final Registry<Collidable> collidables;
    private final IdentityRegistry identities;
    private final CollisionDetector detector;
    private final SpatialTransform spatial = new SpatialTransform();
    private int maximumDisplacementIterations = DEFAULT_MAXIMUM_DISPLACEMENT_ITERATIONS;

    public RigidBodyResponseSolver(ConstructionRegistry construction, Registry<PhysicalBody> physicalBodies, Registry<Collidable> collidables, IdentityRegistry identities) {
        this.construction = Objects.requireNonNull(construction, "construction");
        this.physicalBodies = Objects.requireNonNull(physicalBodies, "physicalBodies");
        this.collidables = Objects.requireNonNull(collidables, "collidables");
        this.identities = Objects.requireNonNull(identities, "identities");
        detector = new CollisionDetector(collidables, identities);
    }

    /**
     * Applies all accumulated external impulses as one summed change, then projects connected attachment velocities.
     * The impulse accumulator is expressed in parent-relative axes and angular impulse is about the center of mass.
     */
    public void resolveRequestedImpulses() {
        List<BodyChanges.Change> changes = new ArrayList<>();
        ImmutableReferenceFrame root = null;
        for (PhysicalBody body : physicalBodies) {
            Vec2 impulse = body.getAccumulatedImpulse();
            double angular = body.getAccumulatedAngularImpulse() / body.getMomentOfInertia();
            if (impulse.x != 0 || impulse.y != 0 || angular != 0) {
                ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(body, identities);
                root = parent;
                while (root.getParentID() != null) root = ReferenceFrameTransform.parentOf(root, identities);
                Vec2 delta = FrameDynamics.rootOrientation(parent, identities).rotate(new Vec2(impulse.x / body.getMass(), impulse.y / body.getMass()));
                changes.add(new BodyChanges.Change(body, delta, angular));
            }
        }
        if (!changes.isEmpty()) BodyChanges.apply(physicalBodies, identities, root, changes, false);
        for (PhysicalBody body : physicalBodies) body.clearImpulses();
        List<ConstraintIsland> islands = createIslands(List.of(), Map.of());
        for (ConstraintIsland island : islands) {
            List<ConstraintRow> rows = captureRows(island, ResponseKind.IMPULSE);
            resolveImpulseRows(island, rows, ResponseKind.IMPULSE);
        }
        requireConnectionVelocities();
    }

    /** Detects current contacts and jointly resolves their normal impulses and active point-connection impulses. */
    public void resolveCollisionImpulses() {
        List<CollisionPair> pairs = detector.detect();
        requireRegisteredForPhysics(pairs);
        List<ConstraintIsland> islands = createIslands(pairs, Map.of());
        for (ConstraintIsland island : islands) {
            List<ConstraintRow> rows = captureRows(island, ResponseKind.IMPULSE);
            resolveImpulseRows(island, rows, ResponseKind.IMPULSE);
        }
        requireConnectionVelocities();
    }

    /** Removes any newly approaching normal or connection velocity introduced by pose corrections, without restitution. */
    public void resolvePostDisplacementVelocities() {
        List<CollisionPair> pairs = detector.detect();
        requireRegisteredForPhysics(pairs);
        List<ConstraintIsland> islands = createIslands(pairs, Map.of());
        for (ConstraintIsland island : islands) {
            List<ConstraintRow> rows = captureRows(island, ResponseKind.POST_DISPLACEMENT_VELOCITY);
            resolveImpulseRows(island, rows, ResponseKind.POST_DISPLACEMENT_VELOCITY);
        }
        requireConnectionVelocities();
    }

    /**
     * Applies requested displacements together with connection and contact corrections, recalculating contacts after
     * each pass. Failure to converge is bounded and leaves the best finite pose found.
     */
    public void resolveDisplacements() {
        List<CollisionPair> pairs = detector.detect();
        requireRegisteredForPhysics(pairs);
        Map<ID, RequestedDisplacement> requested = captureRequestedDisplacements();
        List<PoseState> initialPose = capturePose();
        clearRequestedDisplacements();
        List<ConstraintIsland> islands = createIslands(pairs, requested);
        boolean hasRequested = !requested.isEmpty();
        double currentError = maximumConstraintError(islands);
        if (!hasRequested && currentError <= DISPLACEMENT_TOLERANCE) {
            return;
        }

        List<PoseState> bestPose = null;
        double bestError = Double.POSITIVE_INFINITY;
        double previousError = Double.POSITIVE_INFINITY;
        int stagnantPasses = 0;
        for (int iteration = 0; iteration < maximumDisplacementIterations; iteration++) {
            pairs = detector.detect();
            requireRegisteredForPhysics(pairs);
            islands = createIslands(pairs, iteration == 0 ? requested : Map.of());
            if (iteration > 0 && maximumConstraintError(islands) <= DISPLACEMENT_TOLERANCE) {
                return;
            }
            boolean applied = false;
            try {
                for (ConstraintIsland island : islands) {
                    Map<ID, BodyCorrection> baseCorrections = iteration == 0 ? captureBaseCorrections(island, requested) : Map.of();
                    List<ConstraintRow> rows = captureRows(island, ResponseKind.DISPLACEMENT);
                    if (!rows.isEmpty() || !baseCorrections.isEmpty()) {
                        resolveDisplacementRows(island, rows, baseCorrections);
                        applied = true;
                    }
                }
            } catch (IllegalStateException | IllegalArgumentException exception) {
                if (bestPose == null) {
                    restorePose(initialPose);
                    applyRequestedDisplacementsDirectly(requested);
                    requireConnectionGeometry();
                    return;
                }
                restorePose(bestPose);
                requireConnectionGeometry();
                return;
            }
            if (!applied) {
                return;
            }

            pairs = detector.detect();
            requireRegisteredForPhysics(pairs);
            islands = createIslands(pairs, Map.of());
            double error = maximumConstraintError(islands);
            if (!Double.isFinite(error)) {
                if (bestPose != null) {
                    restorePose(bestPose);
                }
                return;
            }
            if (error < bestError) {
                bestError = error;
                bestPose = capturePose();
            }
            if (error <= DISPLACEMENT_TOLERANCE) {
                return;
            }
            double improvementThreshold = Math.max(DISPLACEMENT_TOLERANCE * 0.01, Math.abs(previousError) * 1e-12);
            if (error >= previousError - improvementThreshold) {
                stagnantPasses++;
            } else {
                stagnantPasses = 0;
            }
            if (stagnantPasses >= 2) {
                break;
            }
            previousError = error;
        }
        if (bestPose != null) {
            restorePose(bestPose);
        }
        requireConnectionGeometry();
    }

    private void requireConnectionGeometry() {
        for (Connection connection : construction.getConnections()) {
            Component first = construction.getComponent(connection.getFirstComponentID());
            Component second = construction.getComponent(connection.getSecondComponentID());
            if (first instanceof PhysicalBody a && second instanceof PhysicalBody b && physicalBodies.contains(a) && physicalBodies.contains(b)) {
                Vec2 gap = ConstraintGeometry.difference(a, connection.getFirstAttachmentPoint(), b, connection.getSecondAttachmentPoint(), a, identities, false);
                if (Math.hypot(gap.x, gap.y) > DISPLACEMENT_TOLERANCE) {
                    throw new IllegalStateException("Point connection " + connection.getID() + " did not converge; gap is " + Math.hypot(gap.x, gap.y) + " meters");
                }
            }
        }
    }

    private void requireConnectionVelocities() {
        for (Connection connection : construction.getConnections()) {
            Component first = construction.getComponent(connection.getFirstComponentID());
            Component second = construction.getComponent(connection.getSecondComponentID());
            if (first instanceof PhysicalBody a && second instanceof PhysicalBody b && physicalBodies.contains(a) && physicalBodies.contains(b)) {
                Vec2 difference = ConstraintGeometry.difference(a, connection.getFirstAttachmentPoint(), b, connection.getSecondAttachmentPoint(), a, identities, true);
                double error = Math.hypot(difference.x, difference.y);
                if (error > VELOCITY_TOLERANCE * 10) {
                    throw new IllegalStateException("Point connection " + connection.getID() + " velocity correction did not converge; residual is " + error + " m/s");
                }
            }
        }
    }

    /** Sets the bounded number of contact and connection displacement passes. */
    public void setMaximumDisplacementIterations(int iterations) {
        if (iterations < 1) {
            throw new IllegalArgumentException("Maximum displacement iterations must be positive");
        }
        maximumDisplacementIterations = iterations;
    }

    /** {@return the configured maximum number of contact and connection displacement passes} */
    public int getMaximumDisplacementIterations() {
        return maximumDisplacementIterations;
    }

    private void resolveImpulseRows(ConstraintIsland island, List<ConstraintRow> rows, ResponseKind kind) {
        if (rows.isEmpty()) {
            return;
        }
        if (!island.connections.isEmpty() && !island.collisions.isEmpty()) {
            List<ConstraintRow> bilateral = new ArrayList<>();
            for (ConstraintRow row : rows) {
                if (!row.unilateral) bilateral.add(row);
            }
            double[][] mobility = buildMobilityMatrix(bilateral);
            double[] impulses = solveMixedConstraints(bilateral, mobility, VELOCITY_TOLERANCE);
            applyVelocityCorrections(island, createCorrections(island, bilateral, impulses));
            // Restitution uses velocities after the existing joints have been projected.
            rows = captureRows(island, kind);
        }
        double[][] mobility = buildMobilityMatrix(rows);
        double[] multipliers = solveMixedConstraints(rows, mobility, VELOCITY_TOLERANCE);
        Map<ID, BodyCorrection> corrections = createCorrections(island, rows, multipliers);
        applyVelocityCorrections(island, corrections);
    }

    private void resolveDisplacementRows(ConstraintIsland island, List<ConstraintRow> rows, Map<ID, BodyCorrection> baseCorrections) {
        Map<ID, BodyCorrection> corrections = new HashMap<>();
        for (BodyCorrection base : baseCorrections.values()) {
            corrections.put(base.body.getID(), base.copy());
        }
        if (!rows.isEmpty()) {
            double[][] mobility = buildMobilityMatrix(rows);
            double[] rightHandSide = new double[rows.size()];
            for (int index = 0; index < rows.size(); index++) {
                ConstraintRow row = rows.get(index);
                rightHandSide[index] = row.rightHandSide - rowEffect(row, baseCorrections);
            }
            double[] multipliers = solveMixedConstraints(rows, mobility, DISPLACEMENT_TOLERANCE, rightHandSide);
            Map<ID, BodyCorrection> constraintCorrections = createCorrections(island, rows, multipliers);
            for (BodyCorrection correction : constraintCorrections.values()) {
                BodyCorrection combined = corrections.get(correction.body.getID());
                if (combined == null) {
                    corrections.put(correction.body.getID(), correction);
                } else {
                    combined.add(correction);
                }
            }
        }
        applyPoseCorrections(island, corrections);
    }

    private List<ConstraintIsland> createIslands(List<CollisionPair> pairs, Map<ID, RequestedDisplacement> requested) {
        List<Interaction> remaining = new ArrayList<>();
        for (Connection connection : construction.getConnections()) {
            Component first = construction.getComponent(connection.getFirstComponentID());
            Component second = construction.getComponent(connection.getSecondComponentID());
            if (!(first instanceof PhysicalBody firstBody) || !(second instanceof PhysicalBody secondBody)) {
                continue;
            }
            if (!physicalBodies.contains(firstBody) || !physicalBodies.contains(secondBody)) {
                continue;
            }
            remaining.add(new Interaction(firstBody, secondBody, new ActiveConnection(firstBody, secondBody, connection.getFirstAttachmentPoint(), connection.getSecondAttachmentPoint()), null));
        }
        for (CollisionPair pair : pairs) {
            remaining.add(new Interaction(pair.first(), pair.second(), null, pair));
        }

        List<ConstraintIsland> islands = new ArrayList<>();
        while (!remaining.isEmpty()) {
            Interaction seed = remaining.remove(0);
            ConstraintIsland island = new ConstraintIsland();
            island.addBody(seed.firstBody);
            island.addBody(seed.secondBody);
            island.addInteraction(seed);
            boolean expanded = true;
            while (expanded) {
                expanded = false;
                for (int index = 0; index < remaining.size(); index++) {
                    Interaction interaction = remaining.get(index);
                    if (!island.contains(interaction.firstBody) && !island.contains(interaction.secondBody)) {
                        continue;
                    }
                    island.addBody(interaction.firstBody);
                    island.addBody(interaction.secondBody);
                    island.addInteraction(interaction);
                    remaining.remove(index);
                    index--;
                    expanded = true;
                }
            }
            island.commonFrame = findCommonAncestor(island.bodies);
            islands.add(island);
        }

        for (RequestedDisplacement displacement : requested.values()) {
            if (findIsland(islands, displacement.body) != null) {
                continue;
            }
            ConstraintIsland island = new ConstraintIsland();
            island.addBody(displacement.body);
            island.commonFrame = ReferenceFrameTransform.parentOf(displacement.body, identities);
            islands.add(island);
        }
        return islands;
    }

    private static ConstraintIsland findIsland(List<ConstraintIsland> islands, PhysicalBody body) {
        for (ConstraintIsland island : islands) {
            if (island.contains(body)) {
                return island;
            }
        }
        return null;
    }

    private ImmutableReferenceFrame findCommonAncestor(List<PhysicalBody> bodies) {
        ImmutableReferenceFrame common = null;
        for (PhysicalBody body : bodies) {
            if (body.getParentID() == null) {
                throw new IllegalStateException("A responding physical body must have a reference-frame parent");
            }
            ImmutableReferenceFrame parent = identities.require(body.getParentID(), ImmutableReferenceFrame.class);
            common = common == null ? parent : ReferenceFrameTransform.commonAncestor(common, parent, identities);
        }
        return common;
    }

    private List<ConstraintRow> captureRows(ConstraintIsland island, ResponseKind kind) {
        List<ConstraintRow> rows = new ArrayList<>();
        for (ActiveConnection connection : island.connections) {
            EndpointState first = captureEndpoint(connection.firstBody, connection.firstAttachmentPoint, island.commonFrame, kind);
            EndpointState second = captureEndpoint(connection.secondBody, connection.secondAttachmentPoint, island.commonFrame, kind);
            first = measured(first, second, connection.firstAttachmentPoint, connection.secondAttachmentPoint, island.commonFrame, kind);
            rows.add(connectionRow(first, second, new Vec2(1, 0), kind));
            rows.add(connectionRow(first, second, new Vec2(0, 1), kind));
        }
        for (CollisionPair pair : island.collisions) {
            for (Contact contact : pair.contacts()) {
                Vec2 firstPoint = contact.firstPoint();
                Vec2 secondPoint = contact.secondPoint();
                EndpointState first = captureEndpoint(pair.first(), firstPoint, island.commonFrame, kind);
                EndpointState second = captureEndpoint(pair.second(), secondPoint, island.commonFrame, kind);
                first = measured(first, second, firstPoint, secondPoint, island.commonFrame, kind);
                Vec2 normal = new Vec2(contact.normal());
                ReferenceFrameTransform.resolveSpatial(pair.first(), island.commonFrame, identities, spatial);
                spatial.transformDirection(normal, normal);
                double normalLength = Math.hypot(normal.x, normal.y);
                normal.x /= normalLength;
                normal.y /= normalLength;
                Vec2 firstAxis = new Vec2(-normal.x, -normal.y);
                Vec2 secondAxis = new Vec2(normal.x, normal.y);
                boolean velocityResponse = kind != ResponseKind.DISPLACEMENT;
                double value = velocityResponse ? rowValue(firstAxis, first.measurement, secondAxis, second.measurement) : 0;
                double rightHandSide;
                if (kind == ResponseKind.IMPULSE) {
                    double restitution = Math.min(pair.first().getRestitutionCoefficient(), pair.second().getRestitutionCoefficient());
                    double targetSpeed = value < -VELOCITY_TOLERANCE ? -restitution * value : value;
                    rightHandSide = targetSpeed - value;
                } else if (kind == ResponseKind.POST_DISPLACEMENT_VELOCITY) {
                    rightHandSide = Math.max(0, value) - value;
                } else {
                    rightHandSide = contact.penetrationDepth();
                }
                rows.add(new ConstraintRow(first, second, firstAxis, secondAxis, true, kind != ResponseKind.DISPLACEMENT, rightHandSide, ConstraintSource.COLLISION));
            }
        }
        return rows;
    }

    private ConstraintRow connectionRow(EndpointState first, EndpointState second, Vec2 axis, ResponseKind kind) {
        Vec2 negativeAxis = new Vec2(-axis.x, -axis.y);
        double value = rowValue(axis, first.measurement, negativeAxis, second.measurement);
        return new ConstraintRow(first, second, axis, negativeAxis, false, true, -value, ConstraintSource.CONNECTION);
    }

    private EndpointState captureEndpoint(PhysicalBody body, Vec2 localPoint, ImmutableReferenceFrame commonFrame, ResponseKind kind) {
        Vec2 center = body.getCenterOfMass();
        Vec2 lever = new Vec2(localPoint.x - center.x, localPoint.y - center.y);
        ReferenceFrameTransform.resolveSpatial(body, commonFrame, identities, spatial);
        spatial.transformDirection(lever, lever);
        return new EndpointState(body, new Vec2(0, 0), lever);
    }

    private EndpointState measured(EndpointState first, EndpointState second, Vec2 firstPoint, Vec2 secondPoint, ImmutableReferenceFrame axes, ResponseKind kind) {
        Vec2 difference = ConstraintGeometry.difference(first.body, firstPoint, second.body, secondPoint, axes, identities, kind != ResponseKind.DISPLACEMENT);
        return new EndpointState(first.body, difference, first.lever);
    }

    private static double[][] buildMobilityMatrix(List<ConstraintRow> rows) {
        int dimension = rows.size();
        double[][] matrix = new double[dimension][dimension];
        for (int outputIndex = 0; outputIndex < dimension; outputIndex++) {
            ConstraintRow output = rows.get(outputIndex);
            for (int inputIndex = 0; inputIndex < dimension; inputIndex++) {
                ConstraintRow input = rows.get(inputIndex);
                addSharedBodyMobility(matrix, outputIndex, inputIndex, output.first, output.firstAxis, input.first, input.firstAxis, output.allowRotation && input.allowRotation);
                addSharedBodyMobility(matrix, outputIndex, inputIndex, output.first, output.firstAxis, input.second, input.secondAxis, output.allowRotation && input.allowRotation);
                addSharedBodyMobility(matrix, outputIndex, inputIndex, output.second, output.secondAxis, input.first, input.firstAxis, output.allowRotation && input.allowRotation);
                addSharedBodyMobility(matrix, outputIndex, inputIndex, output.second, output.secondAxis, input.second, input.secondAxis, output.allowRotation && input.allowRotation);
            }
        }
        for (int row = 0; row < dimension; row++) {
            for (int column = row + 1; column < dimension; column++) {
                double symmetricValue = (matrix[row][column] + matrix[column][row]) * 0.5;
                matrix[row][column] = symmetricValue;
                matrix[column][row] = symmetricValue;
            }
        }
        return matrix;
    }

    private static void addSharedBodyMobility(double[][] matrix, int outputIndex, int inputIndex, EndpointState output, Vec2 outputAxis, EndpointState input, Vec2 inputAxis, boolean allowRotation) {
        if (!output.body.getID().equals(input.body.getID())) {
            return;
        }
        double value = (outputAxis.x * inputAxis.x + outputAxis.y * inputAxis.y) / output.body.getMass();
        if (allowRotation) {
            double outputTorque = output.lever.x * outputAxis.y - output.lever.y * outputAxis.x;
            double inputTorque = input.lever.x * inputAxis.y - input.lever.y * inputAxis.x;
            value += outputTorque * inputTorque / output.body.getMomentOfInertia();
        }
        matrix[outputIndex][inputIndex] += value;
    }

    private static double[] solveMixedConstraints(List<ConstraintRow> rows, double[][] mobility, double tolerance) {
        double[] rightHandSide = new double[rows.size()];
        for (int index = 0; index < rows.size(); index++) {
            rightHandSide[index] = rows.get(index).rightHandSide;
        }
        return solveMixedConstraints(rows, mobility, tolerance, rightHandSide);
    }

    private static double[] solveMixedConstraints(List<ConstraintRow> rows, double[][] mobility, double tolerance, double[] rightHandSide) {
        int dimension = rows.size();
        boolean[] active = new boolean[dimension];
        for (int index = 0; index < dimension; index++) {
            active[index] = !rows.get(index).unilateral || rightHandSide[index] > ACTIVE_SET_TOLERANCE;
        }
        double[] multipliers = new double[dimension];
        for (int iteration = 0; iteration < MAXIMUM_ACTIVE_SET_ITERATIONS; iteration++) {
            List<Integer> activeIndices = new ArrayList<>();
            for (int index = 0; index < dimension; index++) {
                if (active[index]) {
                    activeIndices.add(index);
                }
            }
            double[] activeSolution = solveActiveSystem(mobility, rightHandSide, activeIndices, tolerance);
            for (int index = 0; index < dimension; index++) {
                multipliers[index] = 0;
            }
            for (int index = 0; index < activeIndices.size(); index++) {
                multipliers[activeIndices.get(index)] = activeSolution[index];
            }

            int removeIndex = -1;
            double mostNegative = -ACTIVE_SET_TOLERANCE;
            for (int index : activeIndices) {
                if (rows.get(index).unilateral && multipliers[index] < mostNegative) {
                    mostNegative = multipliers[index];
                    removeIndex = index;
                }
            }
            if (removeIndex >= 0) {
                active[removeIndex] = false;
                continue;
            }

            int addIndex = -1;
            double largestViolation = ACTIVE_SET_TOLERANCE;
            for (int index = 0; index < dimension; index++) {
                if (active[index] || !rows.get(index).unilateral) {
                    continue;
                }
                double residual = -rightHandSide[index];
                for (int column = 0; column < dimension; column++) {
                    residual += mobility[index][column] * multipliers[column];
                }
                double violation = -residual;
                if (violation > largestViolation) {
                    largestViolation = violation;
                    addIndex = index;
                }
            }
            if (addIndex >= 0) {
                active[addIndex] = true;
                continue;
            }
            for (int index = 0; index < dimension; index++) {
                if (rows.get(index).unilateral && multipliers[index] < 0) {
                    multipliers[index] = 0;
                }
            }
            return multipliers;
        }
        return multipliers;
    }

    private static double[] solveActiveSystem(double[][] mobility, double[] rightHandSide, List<Integer> activeIndices, double tolerance) {
        int size = activeIndices.size();
        if (size == 0) {
            return new double[0];
        }
        double[][] activeMobility = new double[size][size];
        double[] activeRightHandSide = new double[size];
        for (int row = 0; row < size; row++) {
            activeRightHandSide[row] = rightHandSide[activeIndices.get(row)];
            for (int column = 0; column < size; column++) {
                activeMobility[row][column] = mobility[activeIndices.get(row)][activeIndices.get(column)];
            }
        }
        return ConnectionSolver.solveSymmetric(activeMobility, activeRightHandSide, tolerance, false);
    }

    private static Map<ID, BodyCorrection> createCorrections(ConstraintIsland island, List<ConstraintRow> rows, double[] multipliers) {
        Map<ID, BodyCorrection> corrections = new HashMap<>();
        for (PhysicalBody body : island.bodies) {
            corrections.put(body.getID(), new BodyCorrection(body));
        }
        for (int index = 0; index < rows.size(); index++) {
            double multiplier = multipliers[index];
            if (multiplier == 0) {
                continue;
            }
            ConstraintRow row = rows.get(index);
            accumulateCorrection(corrections, row.first, row.firstAxis, multiplier, row.allowRotation);
            accumulateCorrection(corrections, row.second, row.secondAxis, multiplier, row.allowRotation);
        }
        return corrections;
    }

    private static void accumulateCorrection(Map<ID, BodyCorrection> corrections, EndpointState endpoint, Vec2 axis, double multiplier, boolean allowRotation) {
        BodyCorrection correction = corrections.get(endpoint.body.getID());
        double x = axis.x * multiplier;
        double y = axis.y * multiplier;
        double scale = 1 / endpoint.body.getMass();
        correction.centerX += x * scale;
        correction.centerY += y * scale;
        if (allowRotation) {
            correction.angular += (endpoint.lever.x * y - endpoint.lever.y * x) / endpoint.body.getMomentOfInertia();
        }
    }

    private void applyVelocityCorrections(ConstraintIsland island, Map<ID, BodyCorrection> corrections) {
        applyChanges(island.commonFrame, corrections, false);
    }

    private void applyPoseCorrections(ConstraintIsland island, Map<ID, BodyCorrection> corrections) {
        applyChanges(island.commonFrame, corrections, true);
    }

    private void applyChanges(ImmutableReferenceFrame axes, Map<ID, BodyCorrection> corrections, boolean pose) {
        List<BodyChanges.Change> changes = new ArrayList<>();
        for (BodyCorrection correction : corrections.values()) {
            if (correction.centerX != 0 || correction.centerY != 0 || correction.angular != 0) {
                changes.add(new BodyChanges.Change(correction.body, new Vec2(correction.centerX, correction.centerY), correction.angular));
            }
        }
        if (!changes.isEmpty()) BodyChanges.apply(physicalBodies, identities, axes, changes, pose);
    }

    private Map<ID, BodyCorrection> captureBaseCorrections(ConstraintIsland island, Map<ID, RequestedDisplacement> requested) {
        Map<ID, BodyCorrection> corrections = new HashMap<>();
        for (PhysicalBody body : island.bodies) {
            RequestedDisplacement displacement = requested.get(body.getID());
            if (displacement == null) {
                continue;
            }
            ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(body, identities);
            ReferenceFrameTransform.resolveSpatial(parent, island.commonFrame, identities, spatial);
            Vec2 deltaCommon = new Vec2(0, 0);
            spatial.transformDirection(displacement.translation, deltaCommon);
            corrections.put(body.getID(), new BodyCorrection(body, deltaCommon.x, deltaCommon.y, displacement.angular));
        }
        return corrections;
    }

    private static double rowEffect(ConstraintRow row, Map<ID, BodyCorrection> corrections) {
        BodyCorrection first = corrections.get(row.first.body.getID());
        BodyCorrection second = corrections.get(row.second.body.getID());
        Vec2 firstMovement = pointDisplacement(row.first, first);
        Vec2 secondMovement = pointDisplacement(row.second, second);
        return row.firstAxis.x * firstMovement.x + row.firstAxis.y * firstMovement.y
                + row.secondAxis.x * secondMovement.x + row.secondAxis.y * secondMovement.y;
    }

    private static Vec2 pointDisplacement(EndpointState endpoint, BodyCorrection correction) {
        if (correction == null) {
            return new Vec2(0, 0);
        }
        return new Vec2(correction.centerX - correction.angular * endpoint.lever.y, correction.centerY + correction.angular * endpoint.lever.x);
    }

    private static double rowValue(Vec2 firstAxis, Vec2 firstMeasurement, Vec2 secondAxis, Vec2 secondMeasurement) {
        return firstAxis.x * firstMeasurement.x + firstAxis.y * firstMeasurement.y
                + secondAxis.x * secondMeasurement.x + secondAxis.y * secondMeasurement.y;
    }

    private Map<ID, RequestedDisplacement> captureRequestedDisplacements() {
        Map<ID, RequestedDisplacement> requested = new HashMap<>();
        for (PhysicalBody body : physicalBodies) {
            Vec2 translation = body.getAccumulatedDisplacement();
            double angular = body.getAccumulatedAngularDisplacement();
            if (translation.x != 0 || translation.y != 0 || angular != 0) {
                requested.put(body.getID(), new RequestedDisplacement(body, translation, angular));
            }
        }
        return requested;
    }

    private void clearRequestedDisplacements() {
        for (PhysicalBody body : physicalBodies) {
            body.clearDisplacements();
        }
    }

    private void applyRequestedDisplacementsDirectly(Map<ID, RequestedDisplacement> requested) {
        List<BodyChanges.Change> changes = new ArrayList<>();
        ImmutableReferenceFrame root = null;
        for (RequestedDisplacement displacement : requested.values()) {
            ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(displacement.body, identities);
            root = parent;
            while (root.getParentID() != null) root = ReferenceFrameTransform.parentOf(root, identities);
            Vec2 delta = FrameDynamics.rootOrientation(parent, identities).rotate(displacement.translation);
            changes.add(new BodyChanges.Change(displacement.body, delta, displacement.angular));
        }
        if (!changes.isEmpty()) BodyChanges.apply(physicalBodies, identities, root, changes, true);
    }

    private double maximumConstraintError(List<ConstraintIsland> islands) {
        double maximum = 0;
        for (ConstraintIsland island : islands) {
            for (ActiveConnection connection : island.connections) {
                Vec2 gap = ConstraintGeometry.difference(connection.firstBody, connection.firstAttachmentPoint, connection.secondBody, connection.secondAttachmentPoint, island.commonFrame, identities, false);
                maximum = Math.max(maximum, Math.hypot(gap.x, gap.y));
            }
            for (CollisionPair pair : island.collisions) {
                for (Contact contact : pair.contacts()) {
                    maximum = Math.max(maximum, contact.penetrationDepth());
                }
            }
        }
        return maximum;
    }

    private List<PoseState> capturePose() {
        List<PoseState> states = new ArrayList<>();
        for (PhysicalBody body : physicalBodies) {
            states.add(new PoseState(body, body.getPosition(), body.getOrientation(), body.getVelocity(), body.getAcceleration(), body.getAngularVelocity(), body.getAngularAcceleration()));
        }
        return states;
    }

    private static void restorePose(List<PoseState> states) {
        for (PoseState state : states) {
            state.body.setPosition(state.position);
            state.body.setOrientation(state.orientation);
            state.body.setVelocity(state.velocity);
            state.body.setAcceleration(state.acceleration);
            state.body.setAngularVelocity(state.angularVelocity);
            state.body.setAngularAcceleration(state.angularAcceleration);
        }
    }

    private void requireRegisteredForPhysics(List<CollisionPair> pairs) {
        for (CollisionPair pair : pairs) {
            if (!physicalBodies.contains(pair.first())) {
                throw new IllegalStateException("Collision response requires collidable " + pair.first().getID() + " to be registered for physics integration");
            }
            if (!physicalBodies.contains(pair.second())) {
                throw new IllegalStateException("Collision response requires collidable " + pair.second().getID() + " to be registered for physics integration");
            }
        }
    }

    private static final class ConstraintIsland {
        private final List<PhysicalBody> bodies = new ArrayList<>();
        private final List<ActiveConnection> connections = new ArrayList<>();
        private final List<CollisionPair> collisions = new ArrayList<>();
        private ImmutableReferenceFrame commonFrame;

        private boolean contains(PhysicalBody body) {
            for (PhysicalBody existing : bodies) {
                if (existing.getID().equals(body.getID())) {
                    return true;
                }
            }
            return false;
        }

        private void addBody(PhysicalBody body) {
            if (!contains(body)) {
                bodies.add(body);
            }
        }

        private void addInteraction(Interaction interaction) {
            if (interaction.connection != null) {
                connections.add(interaction.connection);
            }
            if (interaction.collision != null) {
                collisions.add(interaction.collision);
            }
        }
    }

    private record Interaction(PhysicalBody firstBody, PhysicalBody secondBody, ActiveConnection connection, CollisionPair collision) { }

    private record ActiveConnection(PhysicalBody firstBody, PhysicalBody secondBody, Vec2 firstAttachmentPoint, Vec2 secondAttachmentPoint) { }

    private record EndpointState(PhysicalBody body, Vec2 measurement, Vec2 lever) { }

    private record ConstraintRow(EndpointState first, EndpointState second, Vec2 firstAxis, Vec2 secondAxis, boolean unilateral, boolean allowRotation, double rightHandSide, ConstraintSource source) { }

    private record RequestedDisplacement(PhysicalBody body, Vec2 translation, double angular) { }

    private record PoseState(PhysicalBody body, Vec2 position, Angle2D orientation, Vec2 velocity, Vec2 acceleration, double angularVelocity, double angularAcceleration) { }

    private enum ResponseKind {
        IMPULSE,
        POST_DISPLACEMENT_VELOCITY,
        DISPLACEMENT
    }

    private enum ConstraintSource {
        CONNECTION,
        COLLISION
    }

    private static final class BodyCorrection {
        private final PhysicalBody body;
        private double centerX;
        private double centerY;
        private double angular;

        private BodyCorrection(PhysicalBody body) {
            this(body, 0, 0, 0);
        }

        private BodyCorrection(PhysicalBody body, double centerX, double centerY, double angular) {
            this.body = body;
            this.centerX = centerX;
            this.centerY = centerY;
            this.angular = angular;
        }

        private void add(BodyCorrection correction) {
            centerX += correction.centerX;
            centerY += correction.centerY;
            angular += correction.angular;
        }

        private BodyCorrection copy() {
            return new BodyCorrection(body, centerX, centerY, angular);
        }
    }
}
