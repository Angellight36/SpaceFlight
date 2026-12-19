package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.Registry;
import com.angellight.spacegame.construction.Component;
import com.angellight.spacegame.construction.Connection;
import com.angellight.spacegame.construction.ConstructionRegistry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/**
 * Computes rigid point-connection reactions and corrects finite-step constraint drift.
 * Active links are solved together per connected component with a dense minimum-norm pseudoinverse. This supports
 * redundant loops without selecting reactions by registration order, at cubic cost in the number of constraint axes.
 * Eigenmodes below the dimension-scaled roundoff threshold are treated as redundant.
 * Coordinate ancestry is independent of connectivity, including when endpoints are physical ancestors.
 */
public final class ConnectionSolver {
    private static final double POSITION_TOLERANCE = Connection.ACTIVATION_TOLERANCE_METERS;
    private static final double VELOCITY_TOLERANCE = 1e-9;
    private static final double ACCELERATION_TOLERANCE = 1e-9;
    private static final int MAXIMUM_POSITION_ITERATIONS = 32;

    private final ConstructionRegistry construction;
    private final Registry<PhysicalBody> physicalBodies;
    private final IdentityRegistry identities;
    private final SpatialTransform spatial = new SpatialTransform();

    public ConnectionSolver(ConstructionRegistry construction, Registry<PhysicalBody> physicalBodies, IdentityRegistry identities) {
        this.construction = Objects.requireNonNull(construction, "construction");
        this.physicalBodies = Objects.requireNonNull(physicalBodies, "physicalBodies");
        this.identities = Objects.requireNonNull(identities, "identities");
    }

    /**
     * Adds equal and opposite loads that make each active connection's point acceleration agree.
     * Maximum-force metadata is not enforced. Parent-relative integration remains responsible for unconstrained motion;
     * transformed frame motion is considered here only when solving an active connection.
     */
    public void updateForces() {
        for (Island island : activeIslands()) {
            List<ConstraintState> states = captureStates(island, ConstraintTarget.ACCELERATION);
            double[] rightHandSide = createRightHandSide(states);
            if (maximumMagnitude(rightHandSide) <= ACCELERATION_TOLERANCE) {
                continue;
            }
            double[][] mobility = buildMobilityMatrix(states);
            double[] reactions = solveSymmetric(mobility, rightHandSide, ACCELERATION_TOLERANCE, true);
            applyReactionForces(states, reactions);
        }
    }

    /**
     * Explicitly projects attachment positions and velocities onto the rigid constraint set.
     * This is a numerical correction, separate from ordinary body integration; it introduces no damping.
     * Position drift is corrected to 1e-8 meters within 32 iterations, and velocity drift to 1e-9 meters per second.
     * Incompatible connection geometry is restored to its pre-correction state and rejected.
     */
    public void correctConstraints() {
        for (Island island : activeIslands()) {
            List<MotionState> originalStates = captureMotion();
            try {
                correctPositions(island);
                correctVelocities(island);
            } catch (RuntimeException exception) {
                restoreMotion(originalStates);
                throw exception;
            }
        }
    }

    void correctPositionConstraints() {
        for (Island island : activeIslands()) {
            List<MotionState> originalStates = captureMotion();
            try {
                correctPositions(island);
            } catch (RuntimeException exception) {
                restoreMotion(originalStates);
                throw exception;
            }
        }
    }

    void correctVelocityConstraints() {
        for (Island island : activeIslands()) {
            List<MotionState> originalStates = captureMotion();
            try {
                correctVelocities(island);
            } catch (RuntimeException exception) {
                restoreMotion(originalStates);
                throw exception;
            }
        }
    }

    private void correctPositions(Island island) {
        for (int iteration = 0; iteration < MAXIMUM_POSITION_ITERATIONS; iteration++) {
            List<ConstraintState> states = captureStates(island, ConstraintTarget.POSITION);
            double[] rightHandSide = createRightHandSide(states);
            if (maximumMagnitude(rightHandSide) <= POSITION_TOLERANCE) {
                return;
            }
            double[][] mobility = buildMobilityMatrix(states);
            double[] corrections = solveSymmetric(mobility, rightHandSide, POSITION_TOLERANCE, false);
            applyPoseCorrections(island, states, corrections);
        }

        List<ConstraintState> states = captureStates(island, ConstraintTarget.POSITION);
        double remainingGap = maximumMagnitude(createRightHandSide(states));
        if (remainingGap > POSITION_TOLERANCE) {
            throw new IllegalStateException("Point connections have incompatible geometry; remaining gap is " + remainingGap + " meters");
        }
    }

    private void correctVelocities(Island island) {
        List<ConstraintState> states = captureStates(island, ConstraintTarget.VELOCITY);
        double[] rightHandSide = createRightHandSide(states);
        if (maximumMagnitude(rightHandSide) <= VELOCITY_TOLERANCE) {
            return;
        }
        double[][] mobility = buildMobilityMatrix(states);
        double[] impulses = solveSymmetric(mobility, rightHandSide, VELOCITY_TOLERANCE, true);
        applyVelocityCorrections(island, states, impulses);

        List<ConstraintState> correctedStates = captureStates(island, ConstraintTarget.VELOCITY);
        double remainingVelocity = maximumMagnitude(createRightHandSide(correctedStates));
        if (remainingVelocity > VELOCITY_TOLERANCE * 10) {
            throw new IllegalStateException("Point-connection velocity correction did not converge; residual is " + remainingVelocity + " meters per second");
        }
    }

    private List<Island> activeIslands() {
        List<ActiveConnection> remaining = new ArrayList<>();
        for (Connection connection : construction.getConnections()) {
            Component firstComponent = construction.getComponent(connection.getFirstComponentID());
            Component secondComponent = construction.getComponent(connection.getSecondComponentID());
            if (!(firstComponent instanceof PhysicalBody firstBody) || !(secondComponent instanceof PhysicalBody secondBody)) {
                continue;
            }
            if (!physicalBodies.contains(firstBody) || !physicalBodies.contains(secondBody)) {
                continue;
            }
            remaining.add(new ActiveConnection(firstBody, secondBody, connection.getFirstAttachmentPoint(), connection.getSecondAttachmentPoint()));
        }

        List<Island> islands = new ArrayList<>();
        while (!remaining.isEmpty()) {
            List<ActiveConnection> connected = new ArrayList<>();
            List<ID> componentIDs = new ArrayList<>();
            ActiveConnection seed = remaining.remove(0);
            connected.add(seed);
            addComponentID(componentIDs, seed.firstBody.getID());
            addComponentID(componentIDs, seed.secondBody.getID());
            boolean expanded = true;
            while (expanded) {
                expanded = false;
                for (int index = 0; index < remaining.size(); index++) {
                    ActiveConnection candidate = remaining.get(index);
                    if (!componentIDs.contains(candidate.firstBody.getID()) && !componentIDs.contains(candidate.secondBody.getID())) {
                        continue;
                    }
                    connected.add(candidate);
                    addComponentID(componentIDs, candidate.firstBody.getID());
                    addComponentID(componentIDs, candidate.secondBody.getID());
                    remaining.remove(index);
                    index--;
                    expanded = true;
                }
            }

            List<PhysicalBody> islandBodies = new ArrayList<>();
            for (ActiveConnection connection : connected) {
                addBody(islandBodies, connection.firstBody);
                addBody(islandBodies, connection.secondBody);
            }
            ImmutableReferenceFrame commonFrame = findCommonAncestor(islandBodies);
            islands.add(new Island(connected, islandBodies, commonFrame));
        }
        return islands;
    }

    private ImmutableReferenceFrame findCommonAncestor(List<PhysicalBody> islandBodies) {
        ImmutableReferenceFrame common = null;
        for (PhysicalBody body : islandBodies) {
            if (body.getParentID() == null) {
                throw new IllegalStateException("A connected physical component must have a reference-frame parent");
            }
            ImmutableReferenceFrame parent = identities.require(body.getParentID(), ImmutableReferenceFrame.class);
            common = common == null ? parent : ReferenceFrameTransform.commonAncestor(common, parent, identities);
        }
        return common;
    }

    private List<ConstraintState> captureStates(Island island, ConstraintTarget target) {
        List<ConstraintState> states = new ArrayList<>();
        for (ActiveConnection connection : island.connections) {
            EndpointState first = captureEndpoint(connection.firstBody, connection.firstAttachmentPoint, island.commonFrame, target);
            EndpointState second = captureEndpoint(connection.secondBody, connection.secondAttachmentPoint, island.commonFrame, target);
            if (target != ConstraintTarget.ACCELERATION) {
                first = new EndpointState(first.body, first.localPoint, ConstraintGeometry.difference(connection.firstBody, connection.firstAttachmentPoint,
                        connection.secondBody, connection.secondAttachmentPoint, island.commonFrame, identities, target == ConstraintTarget.VELOCITY), first.lever, first.bodyToCommon);
                second = new EndpointState(second.body, second.localPoint, new Vec2(0, 0), second.lever, second.bodyToCommon);
            }
            states.add(new ConstraintState(first, second));
        }
        return states;
    }

    private EndpointState captureEndpoint(PhysicalBody body, Vec2 localPoint, ImmutableReferenceFrame commonFrame, ConstraintTarget target) {
        Vec2 center = body.getCenterOfMass();
        Vec2 lever = new Vec2(localPoint.x - center.x, localPoint.y - center.y);
        ReferenceFrameTransform.resolveSpatial(body, commonFrame, identities, spatial);
        spatial.transformDirection(lever, lever);
        Angle2D bodyToCommon = new Angle2D();
        spatial.getRotation(bodyToCommon);
        Vec2 measurement = target == ConstraintTarget.ACCELERATION ? ConstraintGeometry.acceleration(body, localPoint, commonFrame, identities) : new Vec2(0, 0);
        return new EndpointState(body, localPoint, measurement, lever, bodyToCommon);
    }

    private static double[] createRightHandSide(List<ConstraintState> states) {
        double[] rightHandSide = new double[states.size() * 2];
        for (int index = 0; index < states.size(); index++) {
            ConstraintState state = states.get(index);
            Vec2 first = state.first.measurement;
            Vec2 second = state.second.measurement;
            rightHandSide[index * 2] = second.x - first.x;
            rightHandSide[index * 2 + 1] = second.y - first.y;
        }
        return rightHandSide;
    }

    private static double[][] buildMobilityMatrix(List<ConstraintState> states) {
        int dimension = states.size() * 2;
        double[][] matrix = new double[dimension][dimension];
        for (int outputIndex = 0; outputIndex < states.size(); outputIndex++) {
            ConstraintState output = states.get(outputIndex);
            for (int inputIndex = 0; inputIndex < states.size(); inputIndex++) {
                ConstraintState input = states.get(inputIndex);
                addSharedBodyMobility(matrix, outputIndex, inputIndex, output.first, 1, input.first, 1);
                addSharedBodyMobility(matrix, outputIndex, inputIndex, output.first, 1, input.second, -1);
                addSharedBodyMobility(matrix, outputIndex, inputIndex, output.second, -1, input.first, 1);
                addSharedBodyMobility(matrix, outputIndex, inputIndex, output.second, -1, input.second, -1);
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

    private static void addSharedBodyMobility(double[][] matrix, int outputIndex, int inputIndex, EndpointState output, int outputSign, EndpointState input, int inputSign) {
        if (!output.body.getID().equals(input.body.getID())) {
            return;
        }
        double sign = outputSign * inputSign;
        double mass = output.body.getMass();
        double inertia = output.body.getMomentOfInertia();
        double xx = 1 / mass + output.lever.y * input.lever.y / inertia;
        double xy = -output.lever.y * input.lever.x / inertia;
        double yx = -output.lever.x * input.lever.y / inertia;
        double yy = 1 / mass + output.lever.x * input.lever.x / inertia;
        matrix[outputIndex * 2][inputIndex * 2] += sign * xx;
        matrix[outputIndex * 2][inputIndex * 2 + 1] += sign * xy;
        matrix[outputIndex * 2 + 1][inputIndex * 2] += sign * yx;
        matrix[outputIndex * 2 + 1][inputIndex * 2 + 1] += sign * yy;
    }

    private static void applyReactionForces(List<ConstraintState> states, double[] reactions) {
        for (int index = 0; index < states.size(); index++) {
            ConstraintState state = states.get(index);
            Vec2 firstForceCommon = new Vec2(reactions[index * 2], reactions[index * 2 + 1]);
            Vec2 secondForceCommon = new Vec2(-firstForceCommon.x, -firstForceCommon.y);
            Vec2 firstForceLocal = state.first.bodyToCommon.inverseRotate(firstForceCommon);
            Vec2 secondForceLocal = state.second.bodyToCommon.inverseRotate(secondForceCommon);
            state.first.body.applyForce(firstForceLocal, state.first.localPoint);
            state.second.body.applyForce(secondForceLocal, state.second.localPoint);
        }
    }

    private void applyPoseCorrections(Island island, List<ConstraintState> states, double[] corrections) {
        applyChanges(island, createBodyCorrections(island, states, corrections), true);
    }

    private void applyVelocityCorrections(Island island, List<ConstraintState> states, double[] impulses) {
        applyChanges(island, createBodyCorrections(island, states, impulses), false);
    }

    private void applyChanges(Island island, List<BodyCorrection> corrections, boolean pose) {
        List<BodyChanges.Change> changes = new ArrayList<>();
        for (BodyCorrection correction : corrections) {
            if (correction.centerX != 0 || correction.centerY != 0 || correction.angular != 0) {
                changes.add(new BodyChanges.Change(correction.body, new Vec2(correction.centerX, correction.centerY), correction.angular));
            }
        }
        if (!changes.isEmpty()) BodyChanges.apply(physicalBodies, identities, island.commonFrame, changes, pose);
    }

    private static List<BodyCorrection> createBodyCorrections(Island island, List<ConstraintState> states, double[] values) {
        List<BodyCorrection> corrections = new ArrayList<>();
        for (PhysicalBody body : island.bodies) {
            corrections.add(new BodyCorrection(body));
        }
        for (int index = 0; index < states.size(); index++) {
            ConstraintState state = states.get(index);
            accumulateCorrection(corrections, state.first, 1, values[index * 2], values[index * 2 + 1]);
            accumulateCorrection(corrections, state.second, -1, values[index * 2], values[index * 2 + 1]);
        }
        return corrections;
    }

    private static void accumulateCorrection(List<BodyCorrection> corrections, EndpointState endpoint, int sign, double x, double y) {
        BodyCorrection correction = findCorrection(corrections, endpoint.body.getID());
        double signedX = sign * x;
        double signedY = sign * y;
        correction.centerX += signedX / endpoint.body.getMass();
        correction.centerY += signedY / endpoint.body.getMass();
        correction.angular += (endpoint.lever.x * signedY - endpoint.lever.y * signedX) / endpoint.body.getMomentOfInertia();
    }

    static double[] solveSymmetric(double[][] matrix, double[] rightHandSide, double absoluteTolerance, boolean requireConsistent) {
        int dimension = rightHandSide.length;
        double[][] diagonalized = new double[dimension][];
        double[][] eigenvectors = new double[dimension][dimension];
        for (int row = 0; row < dimension; row++) {
            diagonalized[row] = matrix[row].clone();
            eigenvectors[row][row] = 1;
        }

        int maximumSweeps = 64;
        boolean converged = false;
        for (int sweep = 0; sweep < maximumSweeps; sweep++) {
            double largestDiagonal = 0;
            for (int row = 0; row < dimension; row++) {
                largestDiagonal = Math.max(largestDiagonal, Math.abs(diagonalized[row][row]));
            }
            double pivotThreshold = Math.max(Double.MIN_NORMAL, largestDiagonal * 1e-15);
            for (int first = 0; first < dimension - 1; first++) {
                for (int second = first + 1; second < dimension; second++) {
                    double offDiagonal = diagonalized[first][second];
                    if (Math.abs(offDiagonal) <= pivotThreshold) {
                        continue;
                    }
                    double firstDiagonal = diagonalized[first][first];
                    double secondDiagonal = diagonalized[second][second];
                    double tau = (secondDiagonal - firstDiagonal) / (2 * offDiagonal);
                    double tangent;
                    if (tau >= 0) {
                        tangent = 1 / (tau + Math.hypot(1, tau));
                    } else {
                        tangent = -1 / (-tau + Math.hypot(1, tau));
                    }
                    double cosine = 1 / Math.sqrt(1 + tangent * tangent);
                    double sine = tangent * cosine;
                    for (int index = 0; index < dimension; index++) {
                        if (index == first || index == second) {
                            continue;
                        }
                        double firstValue = diagonalized[index][first];
                        double secondValue = diagonalized[index][second];
                        diagonalized[index][first] = cosine * firstValue - sine * secondValue;
                        diagonalized[first][index] = diagonalized[index][first];
                        diagonalized[index][second] = sine * firstValue + cosine * secondValue;
                        diagonalized[second][index] = diagonalized[index][second];
                    }
                    diagonalized[first][first] = firstDiagonal - tangent * offDiagonal;
                    diagonalized[second][second] = secondDiagonal + tangent * offDiagonal;
                    diagonalized[first][second] = 0;
                    diagonalized[second][first] = 0;
                    for (int index = 0; index < dimension; index++) {
                        double firstVector = eigenvectors[index][first];
                        double secondVector = eigenvectors[index][second];
                        eigenvectors[index][first] = cosine * firstVector - sine * secondVector;
                        eigenvectors[index][second] = sine * firstVector + cosine * secondVector;
                    }
                }
            }
            double largestOffDiagonal = 0;
            largestDiagonal = 0;
            for (int row = 0; row < dimension; row++) {
                largestDiagonal = Math.max(largestDiagonal, Math.abs(diagonalized[row][row]));
                for (int column = row + 1; column < dimension; column++) {
                    largestOffDiagonal = Math.max(largestOffDiagonal, Math.abs(diagonalized[row][column]));
                }
            }
            if (largestOffDiagonal <= Math.max(Double.MIN_NORMAL, largestDiagonal * 1e-14)) {
                converged = true;
                break;
            }
        }
        if (!converged) {
            throw new IllegalStateException("Connection constraint matrix eigensolve did not converge");
        }

        double largestEigenvalue = 0;
        for (int index = 0; index < dimension; index++) {
            largestEigenvalue = Math.max(largestEigenvalue, Math.abs(diagonalized[index][index]));
        }
        // Jacobi diagonalization resolves entries to about 1e-14 of the matrix scale.
        double relativeRoundoff = Math.max(1e-14, 32 * dimension * Math.ulp(1.0));
        double eigenvalueTolerance = largestEigenvalue * relativeRoundoff;
        double[] solution = new double[dimension];
        for (int eigenIndex = 0; eigenIndex < dimension; eigenIndex++) {
            double eigenvalue = diagonalized[eigenIndex][eigenIndex];
            if (eigenvalue < -eigenvalueTolerance) {
                throw new IllegalStateException("Connection constraint matrix is not positive semidefinite");
            }
            if (eigenvalue <= eigenvalueTolerance) {
                continue;
            }
            double projection = 0;
            for (int row = 0; row < dimension; row++) {
                projection += eigenvectors[row][eigenIndex] * rightHandSide[row];
            }
            double coefficient = projection / eigenvalue;
            for (int row = 0; row < dimension; row++) {
                solution[row] += eigenvectors[row][eigenIndex] * coefficient;
            }
        }

        if (requireConsistent) {
            double residualSquared = 0;
            double rightHandSideSquared = 0;
            for (int row = 0; row < dimension; row++) {
                double product = 0;
                for (int column = 0; column < dimension; column++) {
                    product += matrix[row][column] * solution[column];
                }
                double residual = product - rightHandSide[row];
                residualSquared += residual * residual;
                rightHandSideSquared += rightHandSide[row] * rightHandSide[row];
            }
            double residualMagnitude = Math.sqrt(residualSquared);
            double allowedResidual = Math.max(absoluteTolerance, Math.sqrt(rightHandSideSquared) * relativeRoundoff);
            if (residualMagnitude > allowedResidual) {
                throw new IllegalStateException("Connection constraint right-hand side is incompatible with its mobility matrix; residual is " + residualMagnitude);
            }
        }
        return solution;
    }

    private List<MotionState> captureMotion() {
        List<MotionState> states = new ArrayList<>();
        for (PhysicalBody body : physicalBodies) {
            states.add(new MotionState(body, body.getPosition(), body.getOrientation(), body.getVelocity(), body.getAcceleration(), body.getAngularVelocity(), body.getAngularAcceleration()));
        }
        return states;
    }

    private static void restoreMotion(List<MotionState> states) {
        for (MotionState state : states) {
            state.body.setPosition(state.position);
            state.body.setOrientation(state.orientation);
            state.body.setVelocity(state.velocity);
            state.body.setAcceleration(state.acceleration);
            state.body.setAngularVelocity(state.angularVelocity);
            state.body.setAngularAcceleration(state.angularAcceleration);
        }
    }

    private static BodyCorrection findCorrection(List<BodyCorrection> corrections, ID bodyID) {
        for (BodyCorrection correction : corrections) {
            if (correction.body.getID().equals(bodyID)) {
                return correction;
            }
        }
        throw new IllegalStateException("Missing body correction for " + bodyID);
    }

    private static void addComponentID(List<ID> componentIDs, ID id) {
        if (!componentIDs.contains(id)) {
            componentIDs.add(id);
        }
    }

    private static void addBody(List<PhysicalBody> bodies, PhysicalBody body) {
        for (PhysicalBody existing : bodies) {
            if (existing.getID().equals(body.getID())) {
                return;
            }
        }
        bodies.add(body);
    }

    private static double maximumMagnitude(double[] values) {
        double maximum = 0;
        for (double value : values) {
            maximum = Math.max(maximum, Math.abs(value));
        }
        return maximum;
    }

    private record Island(List<ActiveConnection> connections, List<PhysicalBody> bodies, ImmutableReferenceFrame commonFrame) { }

    private record ActiveConnection(PhysicalBody firstBody, PhysicalBody secondBody, Vec2 firstAttachmentPoint, Vec2 secondAttachmentPoint) { }

    private record ConstraintState(EndpointState first, EndpointState second) { }

    private record EndpointState(PhysicalBody body, Vec2 localPoint, Vec2 measurement, Vec2 lever, Angle2D bodyToCommon) { }

    private record MotionState(PhysicalBody body, Vec2 position, Angle2D orientation, Vec2 velocity, Vec2 acceleration, double angularVelocity, double angularAcceleration) { }

    private enum ConstraintTarget {
        POSITION,
        VELOCITY,
        ACCELERATION
    }

    private static final class BodyCorrection {
        private final PhysicalBody body;
        private double centerX;
        private double centerY;
        private double angular;

        private BodyCorrection(PhysicalBody body) {
            this.body = body;
        }
    }
}
