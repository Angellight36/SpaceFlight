package com.angellight.spacegame.server;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.ID;
import com.angellight.spacegame.construction.ComponentPreset;
import com.angellight.spacegame.construction.ForceComponent;
import com.angellight.spacegame.construction.PhysicalComponent;
import com.angellight.spacegame.construction.ThrottleBinding;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.network.ConstructionRequest;
import com.angellight.spacegame.network.ConstructionResult;
import com.angellight.spacegame.physics.ReferenceFrameTransform;
import com.angellight.spacegame.snapshot.SnapshotRotation;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.world.SimulationEnvironment;

class ConstructionServiceTest {
    private static final SnapshotRotation IDENTITY = new SnapshotRotation(0, 0, 0, 1);

    @Test
    void placementRejectsPenetrationAndAllowsTouchingWithoutAllocatingRejectedIDs() {
        Fixture session = new Fixture();
        long root = session.state.universe.getID().getValue();
        var first = session.edit(11, place(ComponentPreset.BLOCK, root, 0, 0, 0));
        assertTrue(first.accepted(), first.message());
        long next = session.state.identification.getCurrentCount();
        var rejected = session.edit(11, place(ComponentPreset.BLOCK, root, 0.8, 0, 0));
        assertFalse(rejected.accepted(), rejected.message());
        assertEquals(next, session.state.identification.getCurrentCount());
        assertEquals(1, session.state.physics.size());
        var touching = session.edit(11, place(ComponentPreset.BLOCK, root, 1, 0, 0));
        assertTrue(touching.accepted(), touching.message());
        assertEquals(2, session.state.collidables.size());
        assertFalse(session.edit(11, place(ComponentPreset.BLOCK, root, Double.NaN, 0, 0)).accepted());
        assertFalse(session.edit(11, place(ComponentPreset.BLOCK, 900, 0, 0, 0)).accepted());
        assertEquals(2, session.state.construction.componentCount());
    }

    @Test
    void nestedFarPlacementInheritsMovingFrameAndItsTangentialVelocity() {
        Fixture session = new Fixture();
        long root = session.state.universe.getID().getValue();
        long carrier = session.place(11, ComponentPreset.BEAM, root, 1e18, 1e18, 1e18);
        PhysicalComponent reference = session.body(carrier);
        reference.setVelocity(new Vec3(10, 20, 30));
        reference.setAngularVelocity(new Vec3(0, 0, 2));
        long mount = session.place(11, ComponentPreset.BLOCK, carrier, 2, 0, 0);
        long part = session.place(11, ComponentPreset.BLOCK, mount, 0, 2.037, 0);
        PhysicalComponent nested = session.body(part);
        var motion = ReferenceFrameTransform.capture(nested, session.state.identities);
        assertEquals(5.926, motion.velocity().x, 1e-12);
        assertEquals(24, motion.velocity().y, 1e-12);
        assertEquals(30, motion.velocity().z, 1e-12);
        assertEquals(2, motion.angularVelocity().z, 1e-12);
        assertEquals(2.037, nested.getPosition().y, 0);
        assertTrue(session.edit(11, new ConstructionRequest.Remove(mount)).accepted());
        assertEquals(reference.getID(), nested.getParentID());
        assertEquals(motion.velocity().x, ReferenceFrameTransform.capture(nested, session.state.identities).velocity().x, 1e-12);
    }

    @Test
    void attachmentChangesAreAtomicAndPermissionsAndGenerationAreChecked() {
        Fixture session = new Fixture();
        long root = session.state.universe.getID().getValue();
        long a = session.place(11, ComponentPreset.BLOCK, root, 0, 0, 0);
        long b = session.place(11, ComponentPreset.BLOCK, a, 1, 0, 0);
        SnapshotVector normal = new SnapshotVector(1, 0, 0);
        var outside = new ConstructionRequest.Attach(a, b, new SnapshotVector(0.5, 0, -0.5), normal, ConstructionRequest.Joint.RIGID);
        assertFalse(session.edit(11, outside).accepted());
        assertEquals(0, session.state.construction.connectionCount());
        var attach = new ConstructionRequest.Attach(a, b, new SnapshotVector(0.5, 0, 0), normal, ConstructionRequest.Joint.RIGID);
        assertFalse(session.edit(12, attach).accepted());
        assertFalse(session.edit(12, place(ComponentPreset.BLOCK, a, 2, 0, 0)).accepted());
        assertTrue(session.edit(11, attach).accepted());
        assertFalse(session.edit(11, attach).accepted());
        assertFalse(session.edit(11, new ConstructionRequest.Attach(a, a, SnapshotVector.ZERO, normal, ConstructionRequest.Joint.POINT)).accepted());
        assertEquals(3, session.state.construction.connectionCount());
        assertFalse(session.edit(11, new ConstructionRequest.Move(b, root, new SnapshotVector(3, 0, 0), IDENTITY)).accepted());
        assertTrue(session.edit(11, new ConstructionRequest.Detach(a, b, -1)).accepted());
        assertTrue(session.edit(11, new ConstructionRequest.Move(b, root, new SnapshotVector(3, 0, 0), IDENTITY)).accepted());
        assertEquals(0, session.state.construction.connectionCount());
        assertFalse(session.service.apply(11, new ConstructionRequest(1, 1, new ConstructionRequest.Remove(b))).accepted());
        session.service.install(session.state);
        session.service.join(11, 50);
        assertFalse(session.service.apply(11, new ConstructionRequest(1, 999, new ConstructionRequest.Remove(b))).accepted());
        assertNotNull(session.body(b));
    }

    @Test
    void sharedSignedChannelReconfigurationAndDisconnectAreAuthoritative() {
        Fixture session = new Fixture();
        long root = session.state.universe.getID().getValue();
        long a = session.place(11, ComponentPreset.THRUSTER, root, 0, 0, 0);
        long b = session.place(11, ComponentPreset.THRUSTER, root, 2, 0, 0);
        long c = session.place(12, ComponentPreset.THRUSTER, root, 4, 0, 0);
        var axis = ThrottleBinding.Channel.JL;
        for (long id : new long[] {a, b, c}) {
            var bind = new ThrottleBinding(axis, id == b ? -1 : 1);
            assertTrue(session.edit(id == c ? 12 : 11, new ConstructionRequest.Configure(id, bind, new SnapshotVector(0, 0, 1), 100)).accepted());
        }
        assertTrue(session.edit(11, new ConstructionRequest.Throttle(-1, axis, 0.75)).accepted());
        assertEquals(0.75, ((ForceComponent) session.body(a)).getThrottle());
        assertEquals(-0.75, ((ForceComponent) session.body(b)).getThrottle());
        assertEquals(0, ((ForceComponent) session.body(c)).getThrottle());
        assertFalse(session.edit(12, new ConstructionRequest.Throttle(a, null, 1)).accepted());
        assertTrue(session.edit(11, new ConstructionRequest.Throttle(b, null, 0.2)).accepted());
        assertEquals(0.2, ((ForceComponent) session.body(b)).getThrottle());
        assertTrue(session.edit(11, new ConstructionRequest.Configure(b, null, new SnapshotVector(1, 0, 0), 120)).accepted());
        assertEquals(0, ((ForceComponent) session.body(b)).getThrottle());
        session.service.disconnect(11);
        assertEquals(0, ((ForceComponent) session.body(a)).getThrottle());
    }

    private static ConstructionRequest.Place place(ComponentPreset preset, long frame, double x, double y, double z) {
        return new ConstructionRequest.Place(preset, frame, false, new SnapshotVector(x, y, z), IDENTITY);
    }

    private static final class Fixture {
        private final GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        private final ConstructionService service = new ConstructionService(state);
        private long sequence;

        private Fixture() {
            service.join(11, 1);
            service.join(12, 1);
        }

        private ConstructionResult edit(long owner, ConstructionRequest.Edit edit) { return service.apply(owner, new ConstructionRequest(1, ++sequence, edit)); }

        private long place(long owner, ComponentPreset preset, long frame, double x, double y, double z) {
            var result = edit(owner, ConstructionServiceTest.place(preset, frame, x, y, z));
            assertTrue(result.accepted(), result.message());
            return result.entity();
        }

        private PhysicalComponent body(long id) { return (PhysicalComponent) state.construction.getComponent(new ID(id)); }
    }
}
