package com.angellight.spacegame.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.Registry;
import com.angellight.spacegame.construction.BasicComponent;
import com.angellight.spacegame.construction.PhysicalComponent;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.CompoundGeometry;
import com.angellight.spacegame.geometry.ConvexPolygon;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.world.BodyFactory;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;

class CollisionDetectorTest {
    @Test
    void collisionParticipationIsExplicitAndComponentRemovalCleansItUp() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent component = createComponent(state, new Circle(1), 0, 0);

        assertFalse(state.collidables.contains(component));
        assertTrue(state.construction.registerForCollision(component));
        assertFalse(state.construction.registerForCollision(component));
        assertTrue(state.collidables.contains(component));
        assertFalse(state.physics.contains(component));
        assertTrue(new CollisionDetector(state.collidables, state.identities).detect().isEmpty());
        assertTrue(state.construction.unregisterFromCollision(component));
        assertFalse(state.collidables.contains(component));
        assertTrue(state.construction.registerForCollision(component));

        assertTrue(state.construction.removeComponent(component.getID()));
        assertFalse(state.collidables.contains(component));
    }

    @Test
    void celestialBodiesCanRegisterAndUnregisterWithoutAutomaticCollisionParticipation() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        CelestialBody body = BodyFactory.planet(state.identification).spawn(state.universe);

        assertFalse(state.collidables.contains(body));
        assertTrue(state.universe.registerForCollision(body));
        assertFalse(state.universe.registerForCollision(body));
        assertTrue(state.collidables.contains(body));
        PhysicalComponent component = createComponent(state, new Circle(0.5), 0, 0);
        state.construction.registerForCollision(component);
        assertEquals(1, new CollisionDetector(state.collidables, state.identities).detect().size());
        assertTrue(state.universe.unregisterFromCollision(body));
        assertFalse(state.collidables.contains(body));
        assertTrue(state.physics.contains(body));
    }

    @Test
    void enumeratesEachEligiblePairOnceIncludingConnectedComponents() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createComponent(state, new Circle(1), 0, 0);
        PhysicalComponent second = createComponent(state, new Circle(1), 1.5, 0);
        PhysicalComponent separated = createComponent(state, new Circle(1), 10, 0);
        state.construction.registerForPhysics(first);
        state.construction.registerForPhysics(second);
        state.construction.createConnection(first.getID(), second.getID(), new Vec2(0.75, 0), new Vec2(-0.75, 0), 10);
        state.construction.registerForCollision(first);
        state.construction.registerForCollision(second);
        state.construction.registerForCollision(separated);

        List<CollisionPair> pairs = new CollisionDetector(state.collidables, state.identities).detect();

        assertEquals(1, pairs.size());
        assertEquals(first, pairs.get(0).first());
        assertEquals(second, pairs.get(0).second());
        assertFalse(pairs.get(0).contacts().isEmpty());
        assertEquals(3, state.collidables.size());
    }

    @Test
    void boundingRadiusRejectsSeparatedPairsAndCirclesReportSeparatedTouchingAndOverlap() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createComponent(state, new Circle(1), 0, 0);
        PhysicalComponent second = createComponent(state, new Circle(1), 3, 0);
        state.construction.registerForCollision(first);
        state.construction.registerForCollision(second);
        CollisionDetector detector = new CollisionDetector(state.collidables, state.identities);

        assertTrue(detector.detect().isEmpty());
        second.setPosition(new Vec2(2, 0));
        CollisionPair touching = detector.detect().get(0);
        assertEquals(0, touching.contacts().get(0).penetrationDepth(), 0);
        assertEquals(touching.contacts().get(0).firstPoint().x, second.getPosition().x + touching.contacts().get(0).secondPoint().x, 1e-12);
        second.setPosition(new Vec2(1, 0));
        Contact overlap = detector.detect().get(0).contacts().get(0);

        assertEquals(1, overlap.penetrationDepth(), 1e-12);
        assertVector(overlap.normal(), 1, 0, 1e-12);
        assertVector(overlap.firstPoint(), 1, 0, 1e-12);
        assertVector(overlap.secondPoint(), -1, 0, 1e-12);
        Vec2 changedNormal = overlap.normal();
        changedNormal.x = 100;
        assertVector(overlap.normal(), 1, 0, 1e-12);
    }

    @Test
    void circleAgainstFlatSurfaceProducesOneBodyLocalContact() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent circle = createComponent(state, new Circle(1), 0, 0);
        PhysicalComponent surface = createComponent(state, new OrientedBox(2, 0.5), 0, 1.4);
        state.construction.registerForCollision(circle);
        state.construction.registerForCollision(surface);

        Contact contact = new CollisionDetector(state.collidables, state.identities).detect().get(0).contacts().get(0);

        assertEquals(0.1, contact.penetrationDepth(), 1e-12);
        assertVector(contact.normal(), 0, 1, 1e-12);
        assertVector(contact.firstPoint(), 0, 1, 1e-12);
        assertVector(contact.secondPoint(), 0, -0.5, 1e-12);
    }

    @Test
    void convexPolygonVertexAgainstFlatSurfaceProducesOneRepresentativeContact() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        Geometry triangle = new ConvexPolygon(List.of(new Point(-2, -2), new Point(2, -2), new Point(0, 0)));
        PhysicalComponent vertex = createComponent(state, triangle, 0, 0);
        PhysicalComponent surface = createComponent(state, new OrientedBox(1, 0.5), 0, 0.4);
        state.construction.registerForCollision(vertex);
        state.construction.registerForCollision(surface);

        List<Contact> contacts = new CollisionDetector(state.collidables, state.identities).detect().get(0).contacts();

        assertEquals(1, contacts.size());
        assertTrue(contacts.get(0).penetrationDepth() > 0);
        assertVector(contacts.get(0).normal(), 0, 1, 1e-10);
    }

    @Test
    void flatSurfacesProduceTwoOuterContactEndpointsAndRotatedGeometryIsDetected() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createComponent(state, new OrientedBox(2, 0.5), 0, 0);
        PhysicalComponent second = createComponent(state, new OrientedBox(2, 0.5), 0, 0.8);
        state.construction.registerForCollision(first);
        state.construction.registerForCollision(second);

        List<Contact> contacts = new CollisionDetector(state.collidables, state.identities).detect().get(0).contacts();
        assertEquals(2, contacts.size());
        assertVector(contacts.get(0).normal(), 0, 1, 1e-12);
        assertVector(contacts.get(1).normal(), 0, 1, 1e-12);
        assertEquals(-2, Math.min(contacts.get(0).firstPoint().x, contacts.get(1).firstPoint().x), 1e-10);
        assertEquals(2, Math.max(contacts.get(0).firstPoint().x, contacts.get(1).firstPoint().x), 1e-10);

        second.setOrientation(new Angle2D(Math.PI / 4));
        assertFalse(new CollisionDetector(state.collidables, state.identities).detect().isEmpty());
    }

    @Test
    void compoundGeometryKeepsSeparateRegionsAndDropsContactsOnCoveredInternalFaces() {
        GameState separatedRegionsState = new GameState(SimulationEnvironment.EMPTY_SPACE);
        Geometry separatedParts = new CompoundGeometry(List.of(new CompoundGeometry.Part(new OrientedBox(0.5, 0.5), -2, 0.4, 0), new CompoundGeometry.Part(new OrientedBox(0.5, 0.5), 2, 0.4, 0)));
        PhysicalComponent separatedCompound = createComponent(separatedRegionsState, separatedParts, 0, 0);
        PhysicalComponent broadSurface = createComponent(separatedRegionsState, new OrientedBox(3, 0.2), 0, 0);
        separatedRegionsState.construction.registerForCollision(separatedCompound);
        separatedRegionsState.construction.registerForCollision(broadSurface);

        List<Contact> separatedContacts = new CollisionDetector(separatedRegionsState.collidables, separatedRegionsState.identities).detect().get(0).contacts();
        assertEquals(4, separatedContacts.size());

        GameState joinedRegionState = new GameState(SimulationEnvironment.EMPTY_SPACE);
        Geometry joinedParts = new CompoundGeometry(List.of(new CompoundGeometry.Part(new OrientedBox(0.5, 0.5), -0.5, 0.4, 0), new CompoundGeometry.Part(new OrientedBox(0.5, 0.5), 0.5, 0.4, 0)));
        PhysicalComponent joinedCompound = createComponent(joinedRegionState, joinedParts, 0, 0);
        PhysicalComponent joinedSurface = createComponent(joinedRegionState, new OrientedBox(2, 0.2), 0, 0);
        joinedRegionState.construction.registerForCollision(joinedCompound);
        joinedRegionState.construction.registerForCollision(joinedSurface);
        List<Contact> joinedContacts = new CollisionDetector(joinedRegionState.collidables, joinedRegionState.identities).detect().get(0).contacts();
        assertEquals(2, joinedContacts.size());

        GameState coveredFaceState = new GameState(SimulationEnvironment.EMPTY_SPACE);
        Geometry overlappingParts = new CompoundGeometry(List.of(new CompoundGeometry.Part(new OrientedBox(0.75, 0.5), -0.4, 0, 0), new CompoundGeometry.Part(new OrientedBox(0.75, 0.5), 0.4, 0, 0)));
        PhysicalComponent compound = createComponent(coveredFaceState, overlappingParts, 0, 0);
        PhysicalComponent circle = createComponent(coveredFaceState, new Circle(0.5), 0.7, 0);
        coveredFaceState.construction.registerForCollision(compound);
        coveredFaceState.construction.registerForCollision(circle);

        List<Contact> externalContacts = new CollisionDetector(coveredFaceState.collidables, coveredFaceState.identities).detect().get(0).contacts();
        assertEquals(1, externalContacts.size());
        assertEquals(1.15, externalContacts.get(0).firstPoint().x, 1e-9);

        GameState containedState = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent containingCompound = createComponent(containedState, overlappingParts, 0, 0);
        PhysicalComponent containedCircle = createComponent(containedState, new Circle(0.1), 0.1, 0);
        containedState.construction.registerForCollision(containingCompound);
        containedState.construction.registerForCollision(containedCircle);
        assertThrows(UnsupportedOperationException.class, new Executable() {
            @Override
            public void execute() {
                new CollisionDetector(containedState.collidables, containedState.identities).detect();
            }
        });
    }

    @Test
    void reversingPairOrderSwapsPointsAndReversesNormal() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent circle = createComponent(state, new Circle(1), 0, 0);
        PhysicalComponent box = createComponent(state, new OrientedBox(1, 1), 1.5, 0.2);
        state.construction.registerForCollision(circle);
        state.construction.registerForCollision(box);
        Contact forward = new CollisionDetector(state.collidables, state.identities).detect().get(0).contacts().get(0);
        Registry<Collidable> reverseOrder = new Registry<>(Collidable.class);
        reverseOrder.add(box);
        reverseOrder.add(circle);

        Contact reverse = new CollisionDetector(reverseOrder, state.identities).detect().get(0).contacts().get(0);

        assertVector(reverse.firstPoint(), forward.secondPoint().x, forward.secondPoint().y, 1e-9);
        assertVector(reverse.secondPoint(), forward.firstPoint().x, forward.firstPoint().y, 1e-9);
        assertVector(reverse.normal(), -forward.normal().x, -forward.normal().y, 1e-9);
        assertEquals(forward.penetrationDepth(), reverse.penetrationDepth(), 1e-9);
    }

    @Test
    void detectionTransformsAcrossFramesAndPreservesLocalPrecisionAtAstronomicalOffsets() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        BasicComponent distantFrame = state.construction.createComponent(new Circle(1), 1, new Vec2(0, 0), 1);
        distantFrame.setPosition(new Vec2(1e18, -1e18));
        BasicComponent firstFrame = state.construction.createComponent(distantFrame.getID(), new Circle(1), 1, new Vec2(0, 0), 1);
        BasicComponent secondFrame = state.construction.createComponent(distantFrame.getID(), new Circle(1), 1, new Vec2(0, 0), 1);
        secondFrame.setPosition(new Vec2(1.5, 0));
        PhysicalComponent first = state.construction.createPhysicalComponent(firstFrame.getID(), new Circle(1), 1, new Vec2(0, 0), 1);
        PhysicalComponent second = state.construction.createPhysicalComponent(secondFrame.getID(), new Circle(1), 1, new Vec2(0, 0), 1);
        state.construction.registerForCollision(first);
        state.construction.registerForCollision(second);

        List<CollisionPair> pairs = new CollisionDetector(state.collidables, state.identities).detect();

        assertEquals(1, pairs.size());
        assertEquals(0.5, pairs.get(0).contacts().get(0).penetrationDepth(), 1e-9);
    }

    @Test
    void coincidentCircleCentersUseAnUnambiguousUnitNormal() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createComponent(state, new Circle(1), 0, 0);
        PhysicalComponent second = createComponent(state, new Circle(2), 0, 0);
        state.construction.registerForCollision(first);
        state.construction.registerForCollision(second);

        Contact contact = new CollisionDetector(state.collidables, state.identities).detect().get(0).contacts().get(0);

        assertEquals(3, contact.penetrationDepth(), 1e-12);
        assertEquals(1, Math.hypot(contact.normal().x, contact.normal().y), 1e-12);
        assertTrue(contact.normal().x > 0);
    }

    @Test
    void collisionDetectionLeavesPhysicalStateAndAccumulatedLoadsUnchanged() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createComponent(state, new Circle(1), 0, 0);
        PhysicalComponent second = createComponent(state, new OrientedBox(1, 1), 1.5, 0);
        first.setVelocity(new Vec2(3, -2));
        first.setAcceleration(new Vec2(0.5, -0.75));
        first.setOrientation(new Angle2D(-0.2));
        first.setAngularVelocity(1.25);
        first.setAngularAcceleration(-0.5);
        first.applyForce(new Vec2(4, 5));
        first.applyTorque(6);
        second.setOrientation(new Angle2D(0.4));
        second.setVelocity(new Vec2(-1, 2));
        second.applyForce(new Vec2(-3, 7));
        second.applyTorque(-8);
        state.construction.registerForCollision(first);
        state.construction.registerForCollision(second);
        Vec2 firstPosition = first.getPosition();
        Vec2 firstVelocity = first.getVelocity();
        Vec2 firstAcceleration = first.getAcceleration();
        Angle2D firstOrientation = first.getOrientation();
        Vec2 firstForce = first.getAccumulatedForce();
        Vec2 secondPosition = second.getPosition();
        Angle2D secondOrientation = second.getOrientation();
        Vec2 secondForce = second.getAccumulatedForce();

        new CollisionDetector(state.collidables, state.identities).detect();

        assertVector(first.getPosition(), firstPosition.x, firstPosition.y, 0);
        assertVector(first.getVelocity(), firstVelocity.x, firstVelocity.y, 0);
        assertVector(first.getAcceleration(), firstAcceleration.x, firstAcceleration.y, 0);
        assertEquals(firstOrientation.getTheta(), first.getOrientation().getTheta(), 0);
        assertVector(first.getAccumulatedForce(), firstForce.x, firstForce.y, 0);
        assertVector(second.getPosition(), secondPosition.x, secondPosition.y, 0);
        assertEquals(secondOrientation.getTheta(), second.getOrientation().getTheta(), 0);
        assertVector(second.getAccumulatedForce(), secondForce.x, secondForce.y, 0);
        assertVector(second.getVelocity(), -1, 2, 0);
        assertVector(second.getAcceleration(), 0, 0, 0);
        assertEquals(1.25, first.getAngularVelocity(), 0);
        assertEquals(-0.5, first.getAngularAcceleration(), 0);
        assertEquals(0, second.getAngularVelocity(), 0);
        assertEquals(0, second.getAngularAcceleration(), 0);
        assertEquals(6, first.getAccumulatedTorque(), 0);
        assertEquals(-8, second.getAccumulatedTorque(), 0);
    }

    @Test
    void unsupportedOverlappingGeometryIsReportedInsteadOfSilentlySkipped() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = createComponent(state, new UnsupportedGeometry(), 0, 0);
        PhysicalComponent second = createComponent(state, new Circle(1), 0, 0);
        state.construction.registerForCollision(first);
        state.construction.registerForCollision(second);

        assertThrows(UnsupportedOperationException.class, new Executable() {
            @Override
            public void execute() {
                new CollisionDetector(state.collidables, state.identities).detect();
            }
        });
    }

    private static PhysicalComponent createComponent(GameState state, Geometry geometry, double x, double y) {
        PhysicalComponent component = state.construction.createPhysicalComponent(geometry, 1, new Vec2(0, 0), 1);
        component.setPosition(new Vec2(x, y));
        return component;
    }

    private static void assertVector(Vec2 actual, double x, double y, double tolerance) {
        assertEquals(x, actual.x, tolerance);
        assertEquals(y, actual.y, tolerance);
    }

    private static final class UnsupportedGeometry implements Geometry {
        @Override
        public double boundingRadius() {
            return 1;
        }

        @Override
        public double support(double nx, double ny) {
            return 1;
        }

        @Override
        public boolean contains(double x, double y) {
            return x * x + y * y <= 1;
        }
    }
}
