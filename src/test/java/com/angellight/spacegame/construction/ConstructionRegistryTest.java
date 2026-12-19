package com.angellight.spacegame.construction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.ID;
import com.angellight.spacegame.MassProperties;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.GeometryMassProperties;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsSolver;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;

class ConstructionRegistryTest {
    @Test
    void physicalBodiesAndComponentsShareMassPropertiesWithoutSharingPhysicalBehavior() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        Component component = state.construction.createComponent(new Circle(2), 8, new Vec2(0.5, -0.25), 6);
        PhysicalBody body = new CelestialBody(state.identification, CelestialBody.Kind.PLANET, 8, 2);
        MassProperties componentProperties = component;
        MassProperties bodyProperties = body;

        assertEquals(8, componentProperties.getMass());
        assertEquals(8, bodyProperties.getMass());
        assertEquals(0.5, componentProperties.getCenterOfMass().x);
        assertEquals(-0.25, componentProperties.getCenterOfMass().y);
        assertEquals(6, componentProperties.getMomentOfInertia());
        assertFalse(body instanceof Component);
        assertFalse(component instanceof PhysicalBody);
    }

    @Test
    void constructionCreationRegistersTheComponentWithOneStableIdentity() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        BasicComponent component = state.construction.createComponent(new Circle(1), 3, new Vec2(0, 0), 2);
        ID componentID = component.getID();

        assertSame(component, state.construction.getComponent(componentID));
        assertSame(component, state.identities.get(componentID));
        assertSame(componentID, component.getID());
        assertEquals(1, state.construction.componentCount());
    }

    @Test
    void acceptsGeometryImplementationsBeyondTheBuiltInShapes() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        Geometry geometry = new CurvedGeometry();
        Component component = state.construction.createComponent(geometry, 4, new Vec2(0, 0), 1);

        assertSame(geometry, component.getGeometry());
        assertTrue(geometry.contains(0, 0));
        assertThrows(UnsupportedOperationException.class, new Executable() {
            @Override
            public void execute() {
                geometry.massProperties(4);
            }
        });
    }

    @Test
    void builtInGeometryKeepsItsExistingUniformDensityMassCalculation() {
        GeometryMassProperties properties = new Circle(2).massProperties(5);

        assertEquals(4 * Math.PI, properties.area(), 1e-12);
        assertEquals(0, properties.centerOfMass().x(), 1e-12);
        assertEquals(0, properties.centerOfMass().y(), 1e-12);
        assertEquals(10, properties.momentOfInertia(), 1e-12);
    }

    @Test
    void rejectsMissingOrInvalidConnectionEndpointsAndProperties() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        Component first = state.construction.createComponent(new Circle(1), 2, new Vec2(0, 0), 1);
        Component second = state.construction.createComponent(new Circle(1), 2, new Vec2(0, 0), 1);
        long nextIDBeforeInvalidCreation = state.identification.getCurrentCount();

        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                state.construction.createConnection(first.getID(), new ID(999_999), new Vec2(0, 0), new Vec2(0, 0), 10);
            }
        });
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                state.construction.createConnection(first.getID(), state.universe.getID(), new Vec2(0, 0), new Vec2(0, 0), 10);
            }
        });
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                state.construction.createConnection(first.getID(), first.getID(), new Vec2(0, 0), new Vec2(0, 0), 10);
            }
        });
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                state.construction.createConnection(first.getID(), second.getID(), new Vec2(Double.NaN, 0), new Vec2(0, 0), 10);
            }
        });
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                state.construction.createConnection(first.getID(), second.getID(), new Vec2(0, 0), new Vec2(0, 0), 0);
            }
        });

        assertEquals(nextIDBeforeInvalidCreation, state.identification.getCurrentCount());
        assertEquals(0, state.construction.connectionCount());
    }

    @Test
    void samePairCanHaveIndependentConnectionsRemovedSeparately() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        Component first = state.construction.createComponent(new Circle(1), 2, new Vec2(0, 0), 1);
        Component second = state.construction.createComponent(new Circle(1), 2, new Vec2(0, 0), 1);
        PointConnection upper = state.construction.createConnection(first.getID(), second.getID(), new Vec2(0, 1), new Vec2(0, 1), 500);
        PointConnection lower = state.construction.createConnection(first.getID(), second.getID(), new Vec2(0, -1), new Vec2(0, -1), 500);

        assertTrue(state.construction.removeConnection(upper.getID()));

        assertNull(state.construction.getConnection(upper.getID()));
        assertNull(state.identities.get(upper.getID()));
        assertSame(lower, state.construction.getConnection(lower.getID()));
        assertEquals(1, state.construction.connectionCount());
    }

    @Test
    void physicalComponentsParticipateOnlyAfterExplicitPhysicsRegistration() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent component = state.construction.createPhysicalComponent(new Circle(1), 2, new Vec2(0, 0), 1);
        component.applyForce(new Vec2(2, 0));
        PhysicsSolver solver = new PhysicsSolver(state.physics, state.identities);

        solver.update(1);
        assertEquals(0, component.getPosition().x, 0);
        assertEquals(2, component.getAccumulatedForce().x, 0);
        assertFalse(state.physics.contains(component));

        assertTrue(state.construction.registerForPhysics(component));
        assertFalse(state.construction.registerForPhysics(component));
        solver.update(1);
        assertEquals(0.5, component.getPosition().x, 1e-12);
        assertEquals(1, component.getVelocity().x, 1e-12);
        assertEquals(0, component.getAccumulatedForce().x, 0);

        assertTrue(state.construction.unregisterFromPhysics(component));
        assertFalse(state.construction.unregisterFromPhysics(component));
        component.setPosition(new Vec2(0, 0));
        component.applyForce(new Vec2(4, 0));
        solver.update(1);
        assertEquals(0, component.getPosition().x, 0);
        assertEquals(4, component.getAccumulatedForce().x, 0);
        assertSame(component, state.construction.getComponent(component.getID()));
        assertSame(component, state.identities.get(component.getID()));
    }

    @Test
    void creatingAnActiveConnectionRequiresCoincidentAttachmentPointsWithoutAllocatingOnFailure() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = state.construction.createPhysicalComponent(new Circle(1), 2, new Vec2(0, 0), 1);
        PhysicalComponent second = state.construction.createPhysicalComponent(new Circle(1), 2, new Vec2(0, 0), 1);
        second.setPosition(new Vec2(2, 0));
        state.construction.registerForPhysics(first);
        state.construction.registerForPhysics(second);
        long nextIDBeforeInvalidCreation = state.identification.getCurrentCount();

        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                state.construction.createConnection(first.getID(), second.getID(), new Vec2(0, 0), new Vec2(0, 0), 100);
            }
        });

        assertEquals(nextIDBeforeInvalidCreation, state.identification.getCurrentCount());
        assertEquals(0, state.construction.connectionCount());
        assertTrue(state.physics.contains(first));
        assertTrue(state.physics.contains(second));
    }

    @Test
    void enablingPhysicsRejectsSeparatedDescriptiveConnectionsBeforeRegistration() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = state.construction.createPhysicalComponent(new Circle(1), 2, new Vec2(0, 0), 1);
        PhysicalComponent second = state.construction.createPhysicalComponent(new Circle(1), 3, new Vec2(0, 0), 1);
        second.setPosition(new Vec2(2, 0));
        Connection firstConnection = state.construction.createConnection(first.getID(), second.getID(), new Vec2(-1, 0), new Vec2(-1, 0), 100);
        Connection secondConnection = state.construction.createConnection(first.getID(), second.getID(), new Vec2(1, 0), new Vec2(1, 0), 100);
        assertTrue(state.construction.registerForPhysics(first));
        Vec2 originalSecondPosition = second.getPosition();

        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                state.construction.registerForPhysics(second);
            }
        });

        assertTrue(state.physics.contains(first));
        assertFalse(state.physics.contains(second));
        assertSame(first, state.construction.getComponent(first.getID()));
        assertSame(second, state.construction.getComponent(second.getID()));
        assertSame(firstConnection, state.construction.getConnection(firstConnection.getID()));
        assertSame(secondConnection, state.construction.getConnection(secondConnection.getID()));
        assertEquals(originalSecondPosition.x, second.getPosition().x, 0);
        assertEquals(originalSecondPosition.y, second.getPosition().y, 0);

        second.setPosition(new Vec2(0, 0));
        assertTrue(state.construction.registerForPhysics(second));
        assertTrue(state.physics.contains(second));
    }

    @Test
    void registeredPhysicalComponentsRespondIndependentlyToForceAndTorque() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent translating = state.construction.createPhysicalComponent(new Circle(1), 2, new Vec2(0, 0), 1);
        PhysicalComponent rotating = state.construction.createPhysicalComponent(new Circle(1), 2, new Vec2(0, 0), 2);
        state.construction.registerForPhysics(translating);
        state.construction.registerForPhysics(rotating);
        translating.applyForce(new Vec2(2, 0));
        rotating.applyTorque(2);

        new PhysicsSolver(state.physics, state.identities).update(1);

        assertEquals(0.5, translating.getPosition().x, 1e-12);
        assertEquals(1, translating.getVelocity().x, 1e-12);
        assertEquals(0, translating.getOrientation().getTheta(), 1e-12);
        assertEquals(0.5, rotating.getOrientation().getTheta(), 1e-12);
        assertEquals(1, rotating.getAngularVelocity(), 1e-12);
        assertEquals(0, rotating.getPosition().x, 1e-12);
    }

    @Test
    void removalCleansRegistriesConnectionsAndFrameRelationshipsWithoutRetiredIDHistory() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent removed = state.construction.createPhysicalComponent(new Circle(1), 2, new Vec2(0, 0), 1);
        PhysicalComponent child = state.construction.createPhysicalComponent(removed.getID(), new Circle(1), 2, new Vec2(0, 0), 1);
        Component firstRemaining = state.construction.createComponent(new Circle(1), 2, new Vec2(0, 0), 1);
        Component secondRemaining = state.construction.createComponent(new Circle(1), 2, new Vec2(0, 0), 1);
        state.construction.registerForPhysics(removed);
        state.construction.registerForPhysics(child);
        Connection attachedFirst = state.construction.createConnection(removed.getID(), firstRemaining.getID(), new Vec2(0, 0), new Vec2(0, 0), 20);
        Connection attachedSecond = state.construction.createConnection(removed.getID(), secondRemaining.getID(), new Vec2(0, 0), new Vec2(0, 0), 20);
        Connection unrelated = state.construction.createConnection(firstRemaining.getID(), secondRemaining.getID(), new Vec2(1, 0), new Vec2(-1, 0), 20);

        assertEquals(List.of(child.getID()), removed.getChildIDs());
        assertEquals(2, child.getDepth());
        assertThrows(IllegalStateException.class, new Executable() {
            @Override
            public void execute() {
                state.identities.remove(removed);
            }
        });
        assertThrows(IllegalStateException.class, new Executable() {
            @Override
            public void execute() {
                state.construction.removeComponent(removed.getID());
            }
        });
        assertSame(attachedFirst, state.construction.getConnection(attachedFirst.getID()));
        child.changeParentID(state.universe.getID(), state.identities);
        ID removedID = removed.getID();
        assertTrue(state.construction.removeComponent(removedID));

        assertNull(state.construction.getComponent(removedID));
        assertNull(state.identities.get(removedID));
        assertFalse(state.universe.getChildIDs().contains(removedID));
        assertTrue(state.universe.getChildIDs().contains(child.getID()));
        assertEquals(1, child.getDepth());
        assertFalse(state.physics.contains(removed));
        assertSame(child, state.construction.getComponent(child.getID()));
        assertTrue(state.physics.contains(child));
        assertNull(state.construction.getConnection(attachedFirst.getID()));
        assertNull(state.construction.getConnection(attachedSecond.getID()));
        assertNull(state.identities.get(attachedFirst.getID()));
        assertNull(state.identities.get(attachedSecond.getID()));
        assertSame(unrelated, state.construction.getConnection(unrelated.getID()));
        assertSame(firstRemaining, state.construction.getComponent(firstRemaining.getID()));
        assertSame(secondRemaining, state.construction.getComponent(secondRemaining.getID()));

        PhysicalComponent replacement = state.construction.createPhysicalComponent(new Circle(1), 2, new Vec2(0, 0), 1);
        assertTrue(replacement.getID().getValue() > removedID.getValue());
        assertTrue(state.construction.removeComponent(child.getID()));
        assertFalse(state.physics.contains(child));
        assertNull(state.identities.get(child.getID()));
    }

    private static final class CurvedGeometry implements Geometry {
        @Override
        public double boundingRadius() {
            return 1;
        }

        @Override
        public double support(double nx, double ny) {
            return Math.hypot(nx, ny);
        }

        @Override
        public boolean contains(double x, double y) {
            return Math.pow(x, 4) + Math.pow(y, 4) <= 1;
        }
    }
}
