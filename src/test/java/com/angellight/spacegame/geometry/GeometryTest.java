package com.angellight.spacegame.geometry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameSerialization;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.physics.Collider;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationParser;
import com.angellight.spacegame.world.SimulationEnvironment;

class GeometryTest {
    @Test
    void transformationsAreLocalAndImmutable() {
        OrientedBox shape = new OrientedBox(2, 1);
        var part = shape.transform(8, -3, new Angle2D(Math.PI / 2));
        var region = new CompoundGeometry(List.of(part));
        assertEquals(9, region.support(1, 0), 1e-12);
        assertEquals(-1, region.support(0, 1), 1e-12);
        assertTrue(region.contains(8.8, -1.5));
        assertFalse(region.contains(9.1, -1.5));
        assertEquals(2, shape.support(1, 0));
        assertEquals(-3, part.transform(Point.ORIGIN).y());
        assertEquals(8, region.massProperties(1).area(), 1e-12);
    }

    @Test
    void crossShapedUnionCountsRotatedOverlapOnce() {
        OrientedBox bar = new OrientedBox(2, 1);
        var cross = new CompoundGeometry(List.of(new CompoundGeometry.Part(bar, 3, -4, 0), new CompoundGeometry.Part(bar, 3, -4, Math.PI / 2)));
        MassProperties mass = cross.massProperties(6);
        assertEquals(12, mass.area(), 1e-12);
        assertEquals(3, mass.centerOfMass().x(), 1e-12);
        assertEquals(-4, mass.centerOfMass().y(), 1e-12);
        assertEquals(12, mass.momentOfInertia(), 1e-12);
        assertEquals(16, cross.boundingBox().massProperties(6).area(), 1e-12);
    }

    @Test
    void diskUnionKeepsExactArcsAndRemovesCoincidentBoundaries() {
        Circle disk = new Circle(1);
        var one = new CompoundGeometry.Part(disk, -0.5, 0, 0);
        var two = new CompoundGeometry.Part(disk, 0.5, 0, 1);
        MassProperties mass = new CompoundGeometry(List.of(one, two, two)).massProperties(1);
        assertEquals(4 * Math.PI / 3 + Math.sqrt(3) / 2, mass.area(), 1e-12);
        assertEquals(0, mass.centerOfMass().x(), 1e-12);
        assertEquals(0, mass.centerOfMass().y(), 1e-12);
        MassProperties disjoint = new CompoundGeometry(List.of(one, new CompoundGeometry.Part(disk, 2.5, 0, 0))).massProperties(4);
        assertEquals(2 * Math.PI, disjoint.area(), 1e-12);
        assertEquals(1, disjoint.centerOfMass().x(), 1e-12);
        assertEquals(11, disjoint.momentOfInertia(), 1e-12);
    }

    @Test
    void mixedUnionKeepsOnlyExposedLinesAndArcs() {
        Circle circle = new Circle(1);
        OrientedBox box = new OrientedBox(0.5, 1, -0.5, 0, 0);
        var compound = new CompoundGeometry(List.of(new CompoundGeometry.Part(circle, 0, 0, 0), new CompoundGeometry.Part(box, 0, 0, 0)));
        MassProperties mass = compound.massProperties(1);
        assertEquals(2 + Math.PI / 2, mass.area(), 1e-12);
        assertEquals((-1 + 2d / 3) / mass.area(), mass.centerOfMass().x(), 1e-12);
        assertEquals(0, mass.centerOfMass().y(), 1e-12);
    }

    @Test
    void gameStateRoundTripPreservesMassGeometryAndIndependentCollider() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalBody body = new PhysicalBody(state.identification, 2);
        var triangle = new ConvexPolygon(List.of(Point.ORIGIN, new Point(4, 0), new Point(0, 3)));
        var actual = new CompoundGeometry(List.of(new CompoundGeometry.Part(triangle, 1, 2, 0)));
        body.setMassGeometry(actual);
        body.setCollider(new Collider(actual));
        body.setPosition(7, 8);
        state.physics.bodies.add(body);
        assertSame(actual, body.getMassGeometry());
        assertEquals(7.0 / 3, body.getCenterOfMass().x(), 1e-12);
        assertEquals(3, body.getCenterOfMass().y(), 1e-12);
        assertEquals(25d / 9, body.getMomentOfInertia(), 1e-12);
        assertEquals(actual.boundingBox(), body.getCollider().getGeometry());
        body.setMass(4);
        assertEquals(50d / 9, body.getMomentOfInertia(), 1e-12);

        SerializationBuffer text = new SerializationBuffer();
        text.put("State", state);
        GameState loaded = GameSerialization.createRegistry().bind(SerializationParser.parse(text.toString())).get("State").asObject(GameState.class);
        PhysicalBody restored = loaded.physics.bodies.get(0);
        assertEquals(body.getMassGeometry(), restored.getMassGeometry());
        assertEquals(body.getCollider().getGeometry(), restored.getCollider().getGeometry());
        assertEquals(body.getCenterOfMass(), restored.getCenterOfMass());
        assertEquals(body.getMomentOfInertia(), restored.getMomentOfInertia());
        assertEquals(7, restored.getPosition().x);
        assertEquals(8, restored.getPosition().y);
    }
}
