package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.ID;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.construction.Component;
import com.angellight.spacegame.construction.PhysicalComponent;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.world.SimulationEnvironment;

class ConnectionSolverTest {
    @Test
    void connectedComponentsTranslateTogetherUnderForceWithUnequalMassesAndUnenforcedMaximumForce() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createBody(state, 2, 1, new Vec2(0, 0));
        PhysicalComponent second = createBody(state, 6, 1, new Vec2(2, 0));
        assertEquals(1, state.construction.createConnection(first.getID(), second.getID(), new Vec2(1, 0), new Vec2(-1, 0), 1).getMaximumForce(), 0);
        first.applyForce(new Vec2(12, 0));
        ConnectionSolver connections = new ConnectionSolver(state.construction, state.physics, state.identities);

        connections.correctConstraints();
        connections.updateForces();

        assertEquals(3, first.getAccumulatedForce().x, 1e-10);
        assertEquals(9, second.getAccumulatedForce().x, 1e-10);
        new PhysicsSolver(state.physics).update(0.5);
        connections.correctConstraints();

        assertEquals(0.75, first.getVelocity().x, 1e-10);
        assertEquals(0.75, second.getVelocity().x, 1e-10);
        assertPointCoincidence(state, first, new Vec2(1, 0), second, new Vec2(-1, 0), 1e-9);
    }

    @Test
    void onePointConnectionPreservesFreeRelativeRotation() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createBody(state, 2, 1, new Vec2(0, 0));
        PhysicalComponent second = createBody(state, 3, 2, new Vec2(0, 0));
        state.construction.createConnection(first.getID(), second.getID(), new Vec2(0, 0), new Vec2(0, 0), 100);
        first.applyTorque(2);

        new GameSimulation(state).step(0.5);

        assertEquals(1, first.getAngularVelocity(), 1e-10);
        assertEquals(0, second.getAngularVelocity(), 1e-10);
        assertNotEquals(first.getOrientation().getTheta(), second.getOrientation().getTheta());
        assertPointCoincidence(state, first, new Vec2(0, 0), second, new Vec2(0, 0), 1e-9);
    }

    @Test
    void offCenterReactionUsesForceApplicationToGenerateTorque() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createBody(state, 1, 1, new Vec2(0, 0));
        PhysicalComponent second = createBody(state, 1, 1, new Vec2(1, 0));
        state.construction.createConnection(first.getID(), second.getID(), new Vec2(1, 0), new Vec2(0, 0), 100);
        first.applyForce(new Vec2(0, 10));
        ConnectionSolver connections = new ConnectionSolver(state.construction, state.physics, state.identities);

        connections.correctConstraints();
        connections.updateForces();

        assertEquals(20.0 / 3, first.getAccumulatedForce().y, 1e-9);
        assertEquals(10.0 / 3, second.getAccumulatedForce().y, 1e-9);
        assertEquals(-10.0 / 3, first.getAccumulatedTorque(), 1e-9);
        assertEquals(0, second.getAccumulatedTorque(), 1e-9);
    }

    @Test
    void reactionAccountsForExistingAngularMotionAtOffsetAttachments() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createBody(state, 1, 1, new Vec2(0, 0));
        PhysicalComponent second = createBody(state, 1, 1, new Vec2(2, 0));
        first.setVelocity(new Vec2(0, -1));
        second.setVelocity(new Vec2(0, -1));
        first.setAngularVelocity(1);
        second.setAngularVelocity(-1);
        state.construction.createConnection(first.getID(), second.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        ConnectionSolver connections = new ConnectionSolver(state.construction, state.physics, state.identities);

        connections.correctConstraints();
        connections.updateForces();

        assertEquals(1, first.getAccumulatedForce().x, 1e-9);
        assertEquals(-1, second.getAccumulatedForce().x, 1e-9);
        assertEquals(0, first.getAccumulatedTorque(), 1e-9);
        assertEquals(0, second.getAccumulatedTorque(), 1e-9);
    }

    @Test
    void tShapedTwoRodAssemblyKeepsItsSingleAttachmentCoincidentWhileItRotates() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent crossbar = state.construction.createPhysicalComponent(new OrientedBox(2, 0.2), 4, new Vec2(0, 0), 5.386);
        PhysicalComponent stem = state.construction.createPhysicalComponent(new OrientedBox(0.2, 1.5), 2, new Vec2(0, 0), 3.08);
        crossbar.setPosition(new Vec2(0, 0));
        stem.setPosition(new Vec2(0, 1.7));
        state.construction.registerForPhysics(crossbar);
        state.construction.registerForPhysics(stem);
        state.construction.createConnection(crossbar.getID(), stem.getID(), new Vec2(0, 0.2), new Vec2(0, -1.5), 200);
        stem.applyTorque(3);
        ConnectionSolver connections = new ConnectionSolver(state.construction, state.physics, state.identities);
        PhysicsSolver physics = new PhysicsSolver(state.physics);

        connections.correctConstraints();
        connections.updateForces();
        physics.update(0.1);
        connections.correctConstraints();

        assertPointCoincidence(state, crossbar, new Vec2(0, 0.2), stem, new Vec2(0, -1.5), 1e-8);
        assertNotEquals(crossbar.getAngularVelocity(), stem.getAngularVelocity());
    }

    @Test
    void twoCompatiblePointConnectionsPreventRelativeRotation() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createBody(state, 2, 2, new Vec2(0, 0));
        PhysicalComponent second = createBody(state, 2, 2, new Vec2(0, 0));
        state.construction.createConnection(first.getID(), second.getID(), new Vec2(0, 1), new Vec2(0, 1), 100);
        state.construction.createConnection(first.getID(), second.getID(), new Vec2(0, -1), new Vec2(0, -1), 100);
        first.applyTorque(8);

        new GameSimulation(state).step(0.25);

        assertEquals(first.getAngularVelocity(), second.getAngularVelocity(), 1e-9);
        assertEquals(first.getOrientation().getTheta(), second.getOrientation().getTheta(), 1e-9);
        assertPointCoincidence(state, first, new Vec2(0, 1), second, new Vec2(0, 1), 1e-8);
        assertPointCoincidence(state, first, new Vec2(0, -1), second, new Vec2(0, -1), 1e-8);
    }

    @Test
    void connectionForcesPropagateThroughAChain() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createBody(state, 1, 1, new Vec2(0, 0));
        PhysicalComponent middle = createBody(state, 2, 1, new Vec2(2, 0));
        PhysicalComponent last = createBody(state, 3, 1, new Vec2(4, 0));
        state.construction.createConnection(first.getID(), middle.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        state.construction.createConnection(middle.getID(), last.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        first.applyForce(new Vec2(18, 0));

        new GameSimulation(state).step(0.2);

        assertEquals(0.6, first.getVelocity().x, 1e-9);
        assertEquals(0.6, middle.getVelocity().x, 1e-9);
        assertEquals(0.6, last.getVelocity().x, 1e-9);
        assertPointCoincidence(state, first, new Vec2(1, 0), middle, new Vec2(-1, 0), 1e-8);
        assertPointCoincidence(state, middle, new Vec2(1, 0), last, new Vec2(-1, 0), 1e-8);
    }

    @Test
    void independentConnectionIslandsDoNotExchangeConstraintLoads() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createBody(state, 1, 1, new Vec2(0, 0));
        PhysicalComponent second = createBody(state, 2, 1, new Vec2(2, 0));
        PhysicalComponent third = createBody(state, 1, 1, new Vec2(20, 0));
        PhysicalComponent fourth = createBody(state, 3, 1, new Vec2(22, 0));
        state.construction.createConnection(first.getID(), second.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        state.construction.createConnection(third.getID(), fourth.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        first.applyForce(new Vec2(6, 0));

        new GameSimulation(state).step(0.5);

        assertEquals(1, first.getVelocity().x, 1e-9);
        assertEquals(1, second.getVelocity().x, 1e-9);
        assertEquals(0, third.getVelocity().x, 1e-9);
        assertEquals(0, fourth.getVelocity().x, 1e-9);
    }

    @Test
    void closedLoopAndRedundantConnectionsRemainStable() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createBody(state, 1, 1, new Vec2(0, 0));
        PhysicalComponent second = createBody(state, 1, 1, new Vec2(0, 0));
        PhysicalComponent third = createBody(state, 1, 1, new Vec2(0, 0));
        state.construction.createConnection(first.getID(), second.getID(), new Vec2(0, 0), new Vec2(0, 0), 100);
        state.construction.createConnection(second.getID(), third.getID(), new Vec2(0, 0), new Vec2(0, 0), 100);
        state.construction.createConnection(third.getID(), first.getID(), new Vec2(0, 0), new Vec2(0, 0), 100);
        state.construction.createConnection(first.getID(), second.getID(), new Vec2(0, 0), new Vec2(0, 0), 100);
        first.applyForce(new Vec2(6, 3));
        second.applyForce(new Vec2(0, 3));

        new GameSimulation(state).step(0.1);

        assertVector(first.getVelocity(), 0.2, 0.2, 1e-8);
        assertVector(second.getVelocity(), 0.2, 0.2, 1e-8);
        assertVector(third.getVelocity(), 0.2, 0.2, 1e-8);
    }

    @Test
    void redundantLoopResultsDoNotDependOnConnectionRegistrationOrder() {
        double[] forward = runRedundantLoop(false);
        double[] reverse = runRedundantLoop(true);

        for (int index = 0; index < forward.length; index++) {
            assertEquals(forward[index], reverse[index], 1e-9);
        }
    }

    @Test
    void repeatedStepsKeepAttachmentDriftWithinTolerance() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createBody(state, 1, 1, new Vec2(0, 0));
        PhysicalComponent second = createBody(state, 1, 1, new Vec2(2, 0));
        state.construction.createConnection(first.getID(), second.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        GameSimulation simulation = new GameSimulation(state);

        for (int step = 0; step < 600; step++) {
            first.applyForce(new Vec2(4, 1));
            simulation.step(1.0 / 60);
            assertPointCoincidence(state, first, new Vec2(1, 0), second, new Vec2(-1, 0), 2e-8);
        }

        assertPointVelocityCoincidence(state, first, new Vec2(1, 0), second, new Vec2(-1, 0), 1e-8);
    }

    @Test
    void velocityProjectionConservesLinearAndAngularMomentumInAnIsolatedFrame() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createBody(state, 1, 1, new Vec2(-1, 0));
        PhysicalComponent second = createBody(state, 1, 1, new Vec2(1, 0));
        first.setVelocity(new Vec2(0, 1));
        second.setVelocity(new Vec2(0, -0.5));
        state.construction.createConnection(first.getID(), second.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        Vec2 initialMomentum = totalLinearMomentum(first, second);
        double initialAngularMomentum = totalAngularMomentum(first, second);

        new ConnectionSolver(state.construction, state.physics, state.identities).correctConstraints();

        assertVector(totalLinearMomentum(first, second), initialMomentum.x, initialMomentum.y, 1e-10);
        assertEquals(initialAngularMomentum, totalAngularMomentum(first, second), 1e-10);
        assertPointCoincidence(state, first, new Vec2(1, 0), second, new Vec2(-1, 0), 1e-10);
    }

    @Test
    void transformsReactionsAcrossStaticIntermediateReferenceFrames() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        TestReferenceFrame firstFrame = createFrame(state, new Vec2(10, -4), new Angle2D(0.6));
        TestReferenceFrame secondFrame = createFrame(state, new Vec2(-8, 5), new Angle2D(-0.35));
        PhysicalComponent first = createBody(state, firstFrame.getID(), 2, 1, new Vec2(0, 0));
        PhysicalComponent second = createBody(state, secondFrame.getID(), 3, 1, new Vec2(0, 0));
        Vec2 firstPoint = ReferenceFrameTransform.transformPosition(first, state.universe, new Vec2(0, 0), state.identities);
        Vec2 secondPosition = ReferenceFrameTransform.transformPosition(state.universe, secondFrame, firstPoint, state.identities);
        second.setPosition(secondPosition);
        state.construction.createConnection(first.getID(), second.getID(), new Vec2(0, 0), new Vec2(0, 0), 100);
        first.applyForce(new Vec2(0, 8));
        ConnectionSolver connections = new ConnectionSolver(state.construction, state.physics, state.identities);
        PhysicsSolver physics = new PhysicsSolver(state.physics);

        connections.correctConstraints();
        connections.updateForces();
        physics.update(0.25);
        connections.correctConstraints();

        assertPointCoincidence(state, first, new Vec2(0, 0), second, new Vec2(0, 0), 1e-8);
        assertEquals(first.getVelocity().x * Math.cos(0.6) - first.getVelocity().y * Math.sin(0.6),
                second.getVelocity().x * Math.cos(-0.35) - second.getVelocity().y * Math.sin(-0.35), 1e-8);
    }

    @Test
    void retainsSmallConnectionCoordinatesAtAstronomicalParentOffsets() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        TestReferenceFrame distantFrame = createFrame(state, new Vec2(1e18, -1e18), new Angle2D(0));
        PhysicalComponent first = createBody(state, distantFrame.getID(), 1, 1, new Vec2(0, 0));
        PhysicalComponent second = createBody(state, distantFrame.getID(), 2, 1, new Vec2(2, 0));
        state.construction.createConnection(first.getID(), second.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        first.applyForce(new Vec2(3, 0));

        new GameSimulation(state).step(0.5);

        assertEquals(0.125, first.getPosition().x, 1e-10);
        assertEquals(2.125, second.getPosition().x, 1e-10);
        assertPointCoincidence(state, first, new Vec2(1, 0), second, new Vec2(-1, 0), 1e-8);
        second.addPosition(new Vec2(0.5, 0));
        assertEquals(0.5, attachmentGap(state, first, new Vec2(1, 0), second, new Vec2(-1, 0)), 1e-9);
    }

    @Test
    void poseCorrectionPreservesCenterOfMassMotionAndConservationState() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = state.construction.createPhysicalComponent(new Circle(1), 2, new Vec2(0.8, 0.4), 5);
        PhysicalComponent second = state.construction.createPhysicalComponent(new Circle(1), 3, new Vec2(-0.5, 0.9), 7);
        state.construction.registerForPhysics(first);
        state.construction.registerForPhysics(second);
        first.setAngularVelocity(2);
        second.setAngularVelocity(-1.5);
        first.setAngularAcceleration(0.5);
        second.setAngularAcceleration(-0.25);
        setCenterOfMassVelocity(first, new Vec2(3, -2));
        setCenterOfMassVelocity(second, new Vec2(3, -2));
        setCenterOfMassAcceleration(first, new Vec2(0.2, 0.7));
        setCenterOfMassAcceleration(second, new Vec2(0.2, 0.7));
        Vec2 attachment = new Vec2(0.2, 1.3);
        state.construction.createConnection(first.getID(), second.getID(), attachment, attachment, 100);
        ConnectionSolver connections = new ConnectionSolver(state.construction, state.physics, state.identities);
        first.setPosition(new Vec2(1e-4, -2e-4));
        Vec2 firstCenterVelocity = first.getCenterOfMassVelocity();
        Vec2 secondCenterVelocity = second.getCenterOfMassVelocity();
        Vec2 firstCenterAcceleration = first.getCenterOfMassAcceleration();
        Vec2 secondCenterAcceleration = second.getCenterOfMassAcceleration();
        double firstAngularVelocity = first.getAngularVelocity();
        double secondAngularVelocity = second.getAngularVelocity();
        double firstAngularAcceleration = first.getAngularAcceleration();
        double secondAngularAcceleration = second.getAngularAcceleration();
        double firstHeading = first.getOrientation().getTheta();
        double secondHeading = second.getOrientation().getTheta();
        Vec2 momentumBefore = totalLinearMomentum(first, second);
        double angularMomentumBefore = totalAngularMomentum(first, second);
        double energyBefore = kineticEnergy(first, second);

        connections.correctPositionConstraints();

        assertNotEquals(firstHeading, first.getOrientation().getTheta());
        assertNotEquals(secondHeading, second.getOrientation().getTheta());
        assertVector(first.getCenterOfMassVelocity(), firstCenterVelocity.x, firstCenterVelocity.y, 1e-10);
        assertVector(second.getCenterOfMassVelocity(), secondCenterVelocity.x, secondCenterVelocity.y, 1e-10);
        assertVector(first.getCenterOfMassAcceleration(), firstCenterAcceleration.x, firstCenterAcceleration.y, 1e-10);
        assertVector(second.getCenterOfMassAcceleration(), secondCenterAcceleration.x, secondCenterAcceleration.y, 1e-10);
        assertEquals(firstAngularVelocity, first.getAngularVelocity(), 0);
        assertEquals(secondAngularVelocity, second.getAngularVelocity(), 0);
        assertEquals(firstAngularAcceleration, first.getAngularAcceleration(), 0);
        assertEquals(secondAngularAcceleration, second.getAngularAcceleration(), 0);
        assertVector(first.getVelocity(), originVelocityForCenterMotion(first, firstCenterVelocity, firstAngularVelocity), 1e-10);
        assertVector(second.getVelocity(), originVelocityForCenterMotion(second, secondCenterVelocity, secondAngularVelocity), 1e-10);
        assertVector(first.getAcceleration(), originAccelerationForCenterMotion(first, firstCenterAcceleration, firstAngularVelocity, firstAngularAcceleration), 1e-10);
        assertVector(second.getAcceleration(), originAccelerationForCenterMotion(second, secondCenterAcceleration, secondAngularVelocity, secondAngularAcceleration), 1e-10);
        assertVector(totalLinearMomentum(first, second), momentumBefore.x, momentumBefore.y, 1e-10);
        assertEquals(angularMomentumBefore, totalAngularMomentum(first, second), 1e-10);
        assertEquals(energyBefore, kineticEnergy(first, second), 1e-10);
        assertPointCoincidence(state, first, attachment, second, attachment, 1e-8);

        connections.correctVelocityConstraints();
        assertPointVelocityCoincidence(state, first, attachment, second, attachment, 1e-9);
    }

    @Test
    void unconnectedBodiesKeepTheirOrdinaryIntegrationBehavior() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createBody(state, 1, 1, new Vec2(0, 0));
        PhysicalComponent second = createBody(state, 1, 1, new Vec2(2, 0));
        PhysicalComponent unconnected = createBody(state, 2, 1, new Vec2(10, 0));
        state.construction.createConnection(first.getID(), second.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        unconnected.applyForce(new Vec2(4, 0));

        new GameSimulation(state).step(1);

        assertEquals(11, unconnected.getPosition().x, 1e-12);
        assertEquals(2, unconnected.getVelocity().x, 1e-10);
    }

    @Test
    void nonParticipatingEndpointsKeepTheirConnectionsDescriptive() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createBody(state, 1, 1, new Vec2(0, 0));
        PhysicalComponent nonParticipant = state.construction.createPhysicalComponent(new Circle(0.5), 1, new Vec2(0, 0), 1);
        nonParticipant.setPosition(new Vec2(2, 0));
        Component nonphysical = state.construction.createComponent(new Circle(0.5), 1, new Vec2(0, 0), 1);
        nonphysical.setPosition(new Vec2(4, 0));
        state.construction.createConnection(first.getID(), nonParticipant.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        state.construction.createConnection(first.getID(), nonphysical.getID(), new Vec2(2, 0), new Vec2(-2, 0), 100);
        first.applyForce(new Vec2(4, 0));
        ConnectionSolver connections = new ConnectionSolver(state.construction, state.physics, state.identities);

        connections.correctConstraints();
        connections.updateForces();

        assertEquals(4, first.getAccumulatedForce().x, 0);
        assertEquals(0, first.getAccumulatedTorque(), 0);
        assertEquals(2, nonParticipant.getPosition().x, 0);
        assertEquals(4, nonphysical.getPosition().x, 0);
    }

    private static PhysicalComponent createBody(GameState state, double mass, double inertia, Vec2 position) {
        return createBody(state, state.universe.getID(), mass, inertia, position);
    }

    private static double[] runRedundantLoop(boolean reverseOrder) {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createBody(state, 1, 1, new Vec2(0, 0));
        PhysicalComponent second = createBody(state, 1, 1, new Vec2(0, 0));
        PhysicalComponent third = createBody(state, 1, 1, new Vec2(0, 0));
        PhysicalComponent[] bodies = {first, second, third};
        int[] firstIndices = {0, 1, 2, 0};
        int[] secondIndices = {1, 2, 0, 1};
        for (int step = 0; step < firstIndices.length; step++) {
            int connectionIndex = reverseOrder ? firstIndices.length - 1 - step : step;
            state.construction.createConnection(bodies[firstIndices[connectionIndex]].getID(), bodies[secondIndices[connectionIndex]].getID(), new Vec2(0, 0), new Vec2(0, 0), 100);
        }
        first.applyForce(new Vec2(6, 3));
        second.applyForce(new Vec2(0, 3));
        new GameSimulation(state).step(0.1);
        Vec2 firstVelocity = first.getVelocity();
        Vec2 secondVelocity = second.getVelocity();
        Vec2 thirdVelocity = third.getVelocity();
        return new double[] {firstVelocity.x, firstVelocity.y, secondVelocity.x, secondVelocity.y, thirdVelocity.x, thirdVelocity.y};
    }

    private static PhysicalComponent createBody(GameState state, ID parentID, double mass, double inertia, Vec2 position) {
        PhysicalComponent body = state.construction.createPhysicalComponent(parentID, new Circle(0.5), mass, new Vec2(0, 0), inertia);
        body.setPosition(position);
        state.construction.registerForPhysics(body);
        return body;
    }

    private static TestReferenceFrame createFrame(GameState state, Vec2 position, Angle2D orientation) {
        TestReferenceFrame frame = new TestReferenceFrame(new ID(state.identification.nextID()), state.universe.getID());
        frame.setPosition(position);
        frame.setOrientation(orientation);
        state.identities.register(frame);
        return frame;
    }

    private static void assertPointCoincidence(GameState state, PhysicalComponent first, Vec2 firstPoint, PhysicalComponent second, Vec2 secondPoint, double tolerance) {
        assertEquals(0, attachmentGap(state, first, firstPoint, second, secondPoint), tolerance);
    }

    private static void assertPointVelocityCoincidence(GameState state, PhysicalComponent first, Vec2 firstPoint, PhysicalComponent second, Vec2 secondPoint, double tolerance) {
        ImmutableReferenceFrame commonFrame = nearestCommonAncestor(state, first, second);
        Vec2 firstVelocity = ReferenceFrameTransform.transformVelocity(first, commonFrame, firstPoint, new Vec2(0, 0), state.identities);
        Vec2 secondVelocity = ReferenceFrameTransform.transformVelocity(second, commonFrame, secondPoint, new Vec2(0, 0), state.identities);
        assertEquals(firstVelocity.x, secondVelocity.x, tolerance);
        assertEquals(firstVelocity.y, secondVelocity.y, tolerance);
    }

    private static double attachmentGap(GameState state, PhysicalComponent first, Vec2 firstPoint, PhysicalComponent second, Vec2 secondPoint) {
        ImmutableReferenceFrame commonFrame = nearestCommonAncestor(state, first, second);
        Vec2 firstPosition = ReferenceFrameTransform.transformPosition(first, commonFrame, firstPoint, state.identities);
        Vec2 secondPosition = ReferenceFrameTransform.transformPosition(second, commonFrame, secondPoint, state.identities);
        return Math.hypot(firstPosition.x - secondPosition.x, firstPosition.y - secondPosition.y);
    }

    private static ImmutableReferenceFrame nearestCommonAncestor(GameState state, PhysicalComponent first, PhysicalComponent second) {
        List<ImmutableReferenceFrame> firstPath = ReferenceFrameTransform.pathToRoot(first, state.identities);
        List<ImmutableReferenceFrame> secondPath = ReferenceFrameTransform.pathToRoot(second, state.identities);
        for (ImmutableReferenceFrame candidate : firstPath) {
            for (ImmutableReferenceFrame other : secondPath) {
                if (candidate.getID().equals(other.getID())) {
                    return candidate;
                }
            }
        }
        throw new IllegalArgumentException("Test components must share a reference-frame root");
    }

    private static Vec2 totalLinearMomentum(PhysicalComponent first, PhysicalComponent second) {
        Vec2 firstVelocity = first.getCenterOfMassVelocity();
        Vec2 secondVelocity = second.getCenterOfMassVelocity();
        return new Vec2(first.getMass() * firstVelocity.x + second.getMass() * secondVelocity.x,
                first.getMass() * firstVelocity.y + second.getMass() * secondVelocity.y);
    }

    private static double totalAngularMomentum(PhysicalComponent first, PhysicalComponent second) {
        Vec2 firstPosition = first.getCenterOfMassPosition();
        Vec2 secondPosition = second.getCenterOfMassPosition();
        Vec2 firstVelocity = first.getCenterOfMassVelocity();
        Vec2 secondVelocity = second.getCenterOfMassVelocity();
        return firstPosition.x * first.getMass() * firstVelocity.y - firstPosition.y * first.getMass() * firstVelocity.x + first.getMomentOfInertia() * first.getAngularVelocity()
                + secondPosition.x * second.getMass() * secondVelocity.y - secondPosition.y * second.getMass() * secondVelocity.x + second.getMomentOfInertia() * second.getAngularVelocity();
    }

    private static double kineticEnergy(PhysicalComponent first, PhysicalComponent second) {
        Vec2 firstVelocity = first.getCenterOfMassVelocity();
        Vec2 secondVelocity = second.getCenterOfMassVelocity();
        return 0.5 * first.getMass() * (firstVelocity.x * firstVelocity.x + firstVelocity.y * firstVelocity.y)
                + 0.5 * first.getMomentOfInertia() * first.getAngularVelocity() * first.getAngularVelocity()
                + 0.5 * second.getMass() * (secondVelocity.x * secondVelocity.x + secondVelocity.y * secondVelocity.y)
                + 0.5 * second.getMomentOfInertia() * second.getAngularVelocity() * second.getAngularVelocity();
    }

    private static void setCenterOfMassVelocity(PhysicalComponent body, Vec2 centerVelocity) {
        Vec2 centerOffset = body.getOrientation().rotate(body.getCenterOfMass());
        double angularVelocity = body.getAngularVelocity();
        body.setVelocity(new Vec2(centerVelocity.x + angularVelocity * centerOffset.y, centerVelocity.y - angularVelocity * centerOffset.x));
    }

    private static void setCenterOfMassAcceleration(PhysicalComponent body, Vec2 centerAcceleration) {
        body.setAcceleration(originAccelerationForCenterMotion(body, centerAcceleration, body.getAngularVelocity(), body.getAngularAcceleration()));
    }

    private static Vec2 originVelocityForCenterMotion(PhysicalComponent body, Vec2 centerVelocity, double angularVelocity) {
        Vec2 centerOffset = body.getOrientation().rotate(body.getCenterOfMass());
        return new Vec2(centerVelocity.x + angularVelocity * centerOffset.y, centerVelocity.y - angularVelocity * centerOffset.x);
    }

    private static Vec2 originAccelerationForCenterMotion(PhysicalComponent body, Vec2 centerAcceleration, double angularVelocity, double angularAcceleration) {
        Vec2 centerOffset = body.getOrientation().rotate(body.getCenterOfMass());
        double angularVelocitySquared = angularVelocity * angularVelocity;
        return new Vec2(centerAcceleration.x + angularAcceleration * centerOffset.y + angularVelocitySquared * centerOffset.x,
                centerAcceleration.y - angularAcceleration * centerOffset.x + angularVelocitySquared * centerOffset.y);
    }

    private static void assertVector(Vec2 actual, double x, double y, double tolerance) {
        assertEquals(x, actual.x, tolerance);
        assertEquals(y, actual.y, tolerance);
    }

    private static void assertVector(Vec2 actual, Vec2 expected, double tolerance) {
        assertVector(actual, expected.x, expected.y, tolerance);
    }

    private static final class TestReferenceFrame implements ReferenceFrame {
        private final ID id;
        private final ID parentID;
        private Vec2 position = new Vec2(0, 0);
        private Vec2 velocity = new Vec2(0, 0);
        private Vec2 acceleration = new Vec2(0, 0);
        private Angle2D orientation = new Angle2D(0);
        private double angularVelocity;
        private double angularAcceleration;

        private TestReferenceFrame(ID id, ID parentID) {
            this.id = id;
            this.parentID = parentID;
        }

        @Override public ID getID() { return id; }
        @Override public ID getParentID() { return parentID; }
        @Override public Vec2 getPosition() { return new Vec2(position.x, position.y); }
        @Override public Angle2D getOrientation() { return new Angle2D(orientation.getCos(), orientation.getSin()); }
        @Override public Vec2 getVelocity() { return new Vec2(velocity.x, velocity.y); }
        @Override public Vec2 getAcceleration() { return new Vec2(acceleration.x, acceleration.y); }
        @Override public double getAngularVelocity() { return angularVelocity; }
        @Override public double getAngularAcceleration() { return angularAcceleration; }
        @Override public void setPosition(Vec2 position) { this.position = new Vec2(position.x, position.y); }
        @Override public void setOrientation(Angle2D orientation) { this.orientation = new Angle2D(orientation.getCos(), orientation.getSin()); }
        @Override public void setVelocity(Vec2 velocity) { this.velocity = new Vec2(velocity.x, velocity.y); }
        @Override public void setAcceleration(Vec2 acceleration) { this.acceleration = new Vec2(acceleration.x, acceleration.y); }
        @Override public void setAngularVelocity(double velocity) { angularVelocity = velocity; }
        @Override public void setAngularAcceleration(double acceleration) { angularAcceleration = acceleration; }
        @Override public void setParentIDRaw(ID parentID) { throw new UnsupportedOperationException("Test frame parent is immutable"); }
    }
}
