package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.construction.BasicComponent;
import com.angellight.spacegame.construction.PhysicalComponent;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.world.SimulationEnvironment;

class RigidBodyResponseSolverTest {
    @Test
    void accumulatedCenterAndOffCenterImpulsesResolveWithoutAdvancingTime() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent body = createBody(state, new Circle(1), 4, 2, 0, 0, true, true);
        body.applyImpulse(new Vec2(2, 0));
        body.applyImpulse(new Vec2(0, 2), new Vec2(1, 0));

        RigidBodyResponseSolver response = response(state);
        response.resolveRequestedImpulses();

        assertEquals(0.5, body.getCenterOfMassVelocity().x, 1e-12);
        assertEquals(0.5, body.getCenterOfMassVelocity().y, 1e-12);
        assertEquals(1, body.getAngularVelocity(), 1e-12);
        assertEquals(0, body.getPosition().x, 0);
        assertEquals(0, state.getSimulationSeconds(), 0);
        assertEquals(0, body.getAccumulatedImpulse().x, 0);
        assertEquals(0, body.getAccumulatedAngularImpulse(), 0);
        response.resolveRequestedImpulses();
        assertEquals(0.5, body.getCenterOfMassVelocity().x, 1e-12);
        assertEquals(1, body.getAngularVelocity(), 1e-12);
    }

    @Test
    void independentImpulseRequestsProduceTheSameResultInEitherOrder() {
        GameState firstState = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createBody(firstState, new Circle(1), 2, 3, 0, 0, true, true);
        first.applyImpulse(new Vec2(3, 1), new Vec2(0, 1));
        first.applyImpulse(new Vec2(-2, 4), new Vec2(1, 0));
        response(firstState).resolveRequestedImpulses();

        GameState secondState = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent second = createBody(secondState, new Circle(1), 2, 3, 0, 0, true, true);
        second.applyImpulse(new Vec2(-2, 4), new Vec2(1, 0));
        second.applyImpulse(new Vec2(3, 1), new Vec2(0, 1));
        response(secondState).resolveRequestedImpulses();

        assertEquals(first.getCenterOfMassVelocity().x, second.getCenterOfMassVelocity().x, 1e-12);
        assertEquals(first.getCenterOfMassVelocity().y, second.getCenterOfMassVelocity().y, 1e-12);
        assertEquals(first.getAngularVelocity(), second.getAngularVelocity(), 1e-12);
    }

    @Test
    void inelasticAndElasticHeadOnImpactsUseRelativeContactVelocity() {
        GameState inelasticState = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent inelasticFirst = createBody(inelasticState, new Circle(1), 1, 1, 0, 0, true, true);
        PhysicalComponent inelasticSecond = createBody(inelasticState, new Circle(1), 1, 1, 1.5, 0, true, true);
        inelasticFirst.setVelocity(new Vec2(1, 0));
        inelasticSecond.setVelocity(new Vec2(-1, 0));
        response(inelasticState).resolveCollisionImpulses();

        assertEquals(0, inelasticFirst.getVelocity().x, 1e-10);
        assertEquals(0, inelasticSecond.getVelocity().x, 1e-10);

        GameState elasticState = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent elasticFirst = createBody(elasticState, new Circle(1), 1, 1, 0, 0, true, true);
        PhysicalComponent elasticSecond = createBody(elasticState, new Circle(1), 1, 1, 1.5, 0, true, true);
        elasticFirst.setVelocity(new Vec2(1, 0));
        elasticSecond.setVelocity(new Vec2(-1, 0));
        elasticFirst.setRestitutionCoefficient(1);
        elasticSecond.setRestitutionCoefficient(1);
        RigidBodyResponseSolver elasticResponse = response(elasticState);
        elasticResponse.resolveCollisionImpulses();

        assertEquals(-1, elasticFirst.getVelocity().x, 1e-10);
        assertEquals(1, elasticSecond.getVelocity().x, 1e-10);
        elasticResponse.resolveCollisionImpulses();
        assertEquals(-1, elasticFirst.getVelocity().x, 1e-10);
        assertEquals(1, elasticSecond.getVelocity().x, 1e-10);
    }

    @Test
    void offCenterImpactChangesAngularVelocityAndSeparatingContactGetsNoAttractiveImpulse() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent offsetCenter = state.construction.createPhysicalComponent(new Circle(1), 2, new Vec2(0, -0.5), 1);
        offsetCenter.setPosition(new Vec2(0, 0));
        state.construction.registerForPhysics(offsetCenter);
        state.construction.registerForCollision(offsetCenter);
        PhysicalComponent other = createBody(state, new Circle(1), 2, 1, 1.5, 0, true, true);
        offsetCenter.setVelocity(new Vec2(1, 0));
        other.setVelocity(new Vec2(-1, 0));
        double angularMomentumBefore = angularMomentum(offsetCenter) + angularMomentum(other);

        response(state).resolveCollisionImpulses();

        assertTrue(Math.abs(offsetCenter.getAngularVelocity()) > 1e-6);
        assertEquals(angularMomentumBefore, angularMomentum(offsetCenter) + angularMomentum(other), 1e-9);
        GameState separatingState = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent separatingFirst = createBody(separatingState, new Circle(1), 1, 1, 0, 0, true, true);
        PhysicalComponent separatingSecond = createBody(separatingState, new Circle(1), 1, 1, 1.5, 0, true, true);
        separatingFirst.setVelocity(new Vec2(-1, 0));
        separatingSecond.setVelocity(new Vec2(1, 0));
        response(separatingState).resolveCollisionImpulses();

        assertEquals(-1, separatingFirst.getVelocity().x, 1e-10);
        assertEquals(1, separatingSecond.getVelocity().x, 1e-10);
    }

    @Test
    void configuredFrictionRemainsInactiveAndDoesNotChangeTangentialVelocity() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createBody(state, new Circle(1), 1, 1, 0, 0, true, true);
        PhysicalComponent second = createBody(state, new Circle(1), 1, 1, 1.5, 0, true, true);
        first.setVelocity(new Vec2(1, 2));
        second.setVelocity(new Vec2(-1, -2));
        first.setFrictionCoefficient(0.8);
        second.setFrictionCoefficient(0.8);

        response(state).resolveCollisionImpulses();

        assertEquals(2, first.getVelocity().y, 1e-12);
        assertEquals(-2, second.getVelocity().y, 1e-12);
    }

    @Test
    void symmetricalTwoPointImpactDoesNotCreateOrderDependentRotation() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent beam = createBody(state, new OrientedBox(4, 0.5), 4, 5, 0, 0, true, true);
        PhysicalComponent surface = createBody(state, new OrientedBox(10, 0.5), 20, 100, 0, -0.4, true, true);
        beam.setVelocity(new Vec2(0, -2));

        response(state).resolveCollisionImpulses();

        assertEquals(0, beam.getAngularVelocity(), 1e-9);
        assertTrue(beam.getVelocity().y > -2);
        assertEquals(beam.getMass() * -2, beam.getMass() * beam.getVelocity().y + surface.getMass() * surface.getVelocity().y, 1e-8);
    }

    @Test
    void connectedComponentReceivesTheCollisionReactionImpulse() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent beam = createBody(state, new Circle(1), 1, 1, 0, 0, true, true);
        PhysicalComponent thruster = createBody(state, new Circle(0.5), 1, 1, 2, 0, true, false);
        PhysicalComponent obstacle = createBody(state, new Circle(1), 1, 1, 1.5, 0, true, true);
        state.construction.createConnection(beam.getID(), thruster.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        beam.setVelocity(new Vec2(1, 0));
        obstacle.setVelocity(new Vec2(0, 0));

        response(state).resolveCollisionImpulses();

        assertEquals(beam.getVelocity().x, thruster.getVelocity().x, 1e-9);
        assertTrue(Math.abs(thruster.getVelocity().x) > 1e-6);
        assertNotEquals(beam.getID(), thruster.getID());
    }

    @Test
    void penetrationCorrectionMovesBodiesWithoutChangingVelocityOrAcceleration() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createBody(state, new Circle(1), 1, 1, 0, 0, true, true);
        PhysicalComponent second = createBody(state, new Circle(1), 1, 1, 1.5, 0, true, true);
        first.setVelocity(new Vec2(2, 3));
        second.setVelocity(new Vec2(-1, 4));
        first.setAcceleration(new Vec2(0.5, -0.25));
        second.setAcceleration(new Vec2(-0.5, 0.25));

        response(state).resolveDisplacements();

        assertEquals(-0.25, first.getPosition().x, 1e-8);
        assertEquals(1.75, second.getPosition().x, 1e-8);
        assertEquals(2, first.getVelocity().x, 1e-12);
        assertEquals(3, first.getVelocity().y, 1e-12);
        assertEquals(0.5, first.getAcceleration().x, 1e-12);
        assertEquals(-0.25, first.getAcceleration().y, 1e-12);
        assertEquals(-1, second.getVelocity().x, 1e-12);
        assertEquals(4, second.getVelocity().y, 1e-12);
    }

    @Test
    void requestedTranslationAndRotationPreserveCenterOfMassMotionAndAcceleration() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent body = state.construction.createPhysicalComponent(new Circle(1), 2, new Vec2(0.5, -0.25), 3);
        state.construction.registerForPhysics(body);
        body.setPosition(new Vec2(4, -2));
        body.setOrientation(new Angle2D(0.3));
        body.setVelocity(new Vec2(6, 7));
        body.setAcceleration(new Vec2(2, -1));
        body.setAngularVelocity(0.75);
        body.setAngularAcceleration(-0.2);
        Vec2 centerVelocity = body.getCenterOfMassVelocity();
        Vec2 centerAcceleration = body.getCenterOfMassAcceleration();
        Vec2 centerPosition = body.getCenterOfMassPosition();
        double heading = body.getOrientation().getTheta();
        body.applyDisplacement(new Vec2(2, -3), 0.4);
        body.applyDisplacement(new Vec2(-1, 1), -0.1);

        response(state).resolveDisplacements();

        assertEquals(centerPosition.x + 1, body.getCenterOfMassPosition().x, 1e-12);
        assertEquals(centerPosition.y - 2, body.getCenterOfMassPosition().y, 1e-12);
        assertEquals(heading + 0.3, body.getOrientation().getTheta(), 1e-12);
        assertEquals(centerVelocity.x, body.getCenterOfMassVelocity().x, 1e-12);
        assertEquals(centerVelocity.y, body.getCenterOfMassVelocity().y, 1e-12);
        assertEquals(centerAcceleration.x, body.getCenterOfMassAcceleration().x, 1e-12);
        assertEquals(centerAcceleration.y, body.getCenterOfMassAcceleration().y, 1e-12);
        assertEquals(0.75, body.getAngularVelocity(), 0);
        assertEquals(-0.2, body.getAngularAcceleration(), 0);
        assertEquals(0, body.getAccumulatedAngularDisplacement(), 0);
    }

    @Test
    void collisionPenetrationCorrectionDoesNotRotateAnOffsetCenterBody() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = state.construction.createPhysicalComponent(new Circle(1), 1, new Vec2(0, -0.5), 1);
        first.setPosition(new Vec2(0, 0));
        state.construction.registerForPhysics(first);
        state.construction.registerForCollision(first);
        PhysicalComponent second = createBody(state, new Circle(1), 1, 1, 1.5, 0, true, true);

        response(state).resolveDisplacements();

        assertEquals(0, first.getOrientation().getTheta(), 0);
        assertEquals(0, second.getOrientation().getTheta(), 0);
    }

    @Test
    void interactingPenetrationsAreRecomputedAndResolvedTogether() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createBody(state, new Circle(1), 1, 1, 0, 0, true, true);
        PhysicalComponent middle = createBody(state, new Circle(1), 1, 1, 1.5, 0, true, true);
        PhysicalComponent last = createBody(state, new Circle(1), 1, 1, 3, 0, true, true);

        response(state).resolveDisplacements();

        assertTrue(middle.getPosition().x - first.getPosition().x >= 2 - 1e-8);
        assertTrue(last.getPosition().x - middle.getPosition().x >= 2 - 1e-8);
        assertEquals(0, first.getOrientation().getTheta(), 0);
        assertEquals(0, middle.getOrientation().getTheta(), 0);
        assertEquals(0, last.getOrientation().getTheta(), 0);
    }

    @Test
    void requestedDisplacementsAreProjectedTogetherWithPointConnections() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createBody(state, new Circle(0.5), 1, 1, 0, 0, true, false);
        PhysicalComponent second = createBody(state, new Circle(0.5), 1, 1, 2, 0, true, false);
        state.construction.createConnection(first.getID(), second.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        first.applyDisplacement(new Vec2(1, 0));

        response(state).resolveDisplacements();

        assertEquals(first.getPosition().x + 1, second.getPosition().x - 1, 1e-8);
        assertEquals(0.5, first.getPosition().x, 1e-8);
        assertEquals(2.5, second.getPosition().x, 1e-8);
    }

    @Test
    void contactResponsePreservesLocalPrecisionUnderAstronomicalParentOffsets() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        BasicComponent distantFrame = state.construction.createComponent(new Circle(1), 1, new Vec2(0, 0), 1);
        distantFrame.setPosition(new Vec2(1e18, -1e18));
        BasicComponent firstFrame = state.construction.createComponent(distantFrame.getID(), new Circle(1), 1, new Vec2(0, 0), 1);
        BasicComponent secondFrame = state.construction.createComponent(distantFrame.getID(), new Circle(1), 1, new Vec2(0, 0), 1);
        secondFrame.setPosition(new Vec2(1.5, 0));
        PhysicalComponent first = state.construction.createPhysicalComponent(firstFrame.getID(), new Circle(1), 1, new Vec2(0, 0), 1);
        PhysicalComponent second = state.construction.createPhysicalComponent(secondFrame.getID(), new Circle(1), 1, new Vec2(0, 0), 1);
        state.construction.registerForPhysics(first);
        state.construction.registerForPhysics(second);
        state.construction.registerForCollision(first);
        state.construction.registerForCollision(second);
        first.setVelocity(new Vec2(1, 0));
        second.setVelocity(new Vec2(-1, 0));

        RigidBodyResponseSolver response = response(state);
        response.resolveCollisionImpulses();
        response.resolveDisplacements();

        Vec2 firstLocalPosition = ReferenceFrameTransform.transformPosition(first, distantFrame, new Vec2(0, 0), state.identities);
        Vec2 secondLocalPosition = ReferenceFrameTransform.transformPosition(second, distantFrame, new Vec2(0, 0), state.identities);
        assertEquals(2, secondLocalPosition.x - firstLocalPosition.x, 1e-8);
        assertEquals(0, first.getVelocity().x, 1e-10);
        assertEquals(0, second.getVelocity().x, 1e-10);
    }

    @Test
    void collisionResponseRejectsAnIndependentlyRegisteredCollidableWithoutPhysicsParticipation() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createBody(state, new Circle(1), 1, 1, 0, 0, true, true);
        PhysicalComponent unintegrated = state.construction.createPhysicalComponent(new Circle(1), 1, new Vec2(0, 0), 1);
        unintegrated.setPosition(new Vec2(1.5, 0));
        state.construction.registerForCollision(unintegrated);

        org.junit.jupiter.api.function.Executable invalidResponse = new org.junit.jupiter.api.function.Executable() {
            @Override
            public void execute() {
                response(state).resolveCollisionImpulses();
            }
        };
        assertThrows(IllegalStateException.class, invalidResponse);
        assertEquals(0, first.getVelocity().x, 0);
    }

    @Test
    void smallBodyTransfersMomentumToAnExtremelyMassiveBody() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent small = createBody(state, new Circle(1), 1, 1, 0, 0, true, true);
        PhysicalComponent massive = createBody(state, new Circle(1), 1e30, 1e30, 1.5, 0, true, true);
        small.setVelocity(new Vec2(1, 0));

        response(state).resolveCollisionImpulses();

        assertTrue(massive.getVelocity().x > 0);
        assertTrue(massive.getVelocity().x < 1e-20);
    }

    @Test
    void repeatedGravityStepsKeepAContactStableAndDoNotAdvanceTimeDuringResponse() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent surface = createBody(state, new Circle(2), 1e9, 1e9, 0, 0, true, true);
        PhysicalComponent resting = createBody(state, new Circle(1), 1, 1, 0, 3, true, true);
        GameSimulation simulation = new GameSimulation(state);

        for (int step = 0; step < 60; step++) {
            resting.applyForce(new Vec2(0, -9.8));
            simulation.step(0.1);
        }

        assertEquals(6, state.getSimulationSeconds(), 1e-12);
        assertTrue(resting.getVelocity().y - surface.getVelocity().y >= -1e-8);
        assertTrue(resting.getPosition().y >= 2.999999);
        assertTrue(surface.getVelocity().y < 0);
    }

    private static PhysicalComponent createBody(GameState state, Geometry geometry, double mass, double momentOfInertia, double x, double y, boolean physics, boolean collision) {
        PhysicalComponent body = state.construction.createPhysicalComponent(geometry, mass, new Vec2(0, 0), momentOfInertia);
        body.setPosition(new Vec2(x, y));
        if (physics) {
            state.construction.registerForPhysics(body);
        }
        if (collision) {
            state.construction.registerForCollision(body);
        }
        return body;
    }

    private static RigidBodyResponseSolver response(GameState state) {
        return new RigidBodyResponseSolver(state.construction, state.physics, state.collidables, state.identities);
    }

    private static double angularMomentum(PhysicalComponent body) {
        Vec2 position = body.getCenterOfMassPosition();
        Vec2 velocity = body.getCenterOfMassVelocity();
        return body.getMass() * (position.x * velocity.y - position.y * velocity.x)
                + body.getMomentOfInertia() * body.getAngularVelocity();
    }
}
