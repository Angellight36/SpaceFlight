package com.angellight.spacegame.server;

import java.util.ArrayList;
import java.util.List;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.construction.Component;
import com.angellight.spacegame.construction.ForceComponent;
import com.angellight.spacegame.construction.PhysicalComponent;
import com.angellight.spacegame.geometry.Box;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.physics.Constants;
import com.angellight.spacegame.physics.KinematicTransform;
import com.angellight.spacegame.physics.ReferenceFrameTransform;
import com.angellight.spacegame.world.CelestialBody;

/** Creates independently simulated components for a joining player. */
final class StarterSpawner {
    private static final Box BEAM = new Box(4, 0.5, 0.5);
    private static final Box THRUSTER = new Box(0.15, 0.15, 0.15);
    private static final double BEAM_MASS = 800;
    private static final double THRUSTER_MASS = 100;
    private static final double MAXIMUM_THRUST = 4000;
    private static final double[][] OFFSETS = {
        {4.15, 0, 0}, {0, 0.65, 0}, {0, 0, 0.65},
        {1, 0.65, 0}, {1, -0.65, 0},
        {1, 0, 0.65}, {1, 0, -0.65},
        {3, 0.65, 0}, {-3, 0.65, 0}
    };
    private static final double[][] DIRECTIONS = {
        {1, 0, 0}, {0, 1, 0}, {0, 0, 1},
        {0, 0, 1}, {0, 0, 1},
        {1, 0, 0}, {1, 0, 0},
        {0, 1, 0}, {0, 1, 0}
    };

    private StarterSpawner() { }

    static ControlAssignment spawn(GameState state) {
        CelestialBody planet = null;
        for (CelestialBody body : state.universe.bodies) {
            if (body.getKind() == CelestialBody.Kind.PLANET) { planet = body; break; }
        }
        if (planet == null) return null;
        double radius = 1.5 * planet.getRadius();
        double angle = findAngle(state, planet.getUniverseCenterOfMassPosition(), radius);
        KinematicTransform motion = new KinematicTransform();
        ReferenceFrameTransform.resolveKinematicToRoot(planet, state.identities, motion);
        Quaternion rotation = new Quaternion();
        motion.getRotation(rotation);
        Vec3 radial = rotation.inverseRotate(new Vec3(radius * Math.cos(angle), radius * Math.sin(angle), 0));
        double speed = Math.sqrt(Constants.GravitationalConstant * planet.getGravitationalMass() / radius);
        Vec3 velocity = rotation.inverseRotate(new Vec3(-speed * Math.sin(angle), speed * Math.cos(angle), 0));
        Vec3 omega = motion.getAngularVelocity();
        Vec3 rotationVelocity = new Vec3(0, 0, 0);
        Vec3.cross(omega, radial, rotationVelocity);
        velocity.set(velocity.x - rotationVelocity.x, velocity.y - rotationVelocity.y, velocity.z - rotationVelocity.z);
        Vec3 center = planet.getCenterOfMass();
        PhysicalComponent beam = state.construction.createPhysicalComponent(planet.getID(), BEAM, BEAM_MASS, new Vec3(0, 0, 0), BEAM.massProperties(BEAM_MASS).inertia());
        beam.setPosition(new Vec3(center.x + radial.x, center.y + radial.y, center.z + radial.z));
        Quaternion heading = new Quaternion();
        Quaternion.fromRotationVector(new Vec3(0, 0, angle), heading);
        Quaternion inverse = new Quaternion();
        rotation.inverse(inverse);
        Quaternion.multiply(inverse, heading, heading);
        beam.setOrientation(heading);
        beam.setVelocity(velocity);
        beam.setAngularVelocity(new Vec3(-omega.x, -omega.y, -omega.z));
        state.construction.registerForPhysics(beam);
        state.construction.registerForCollision(beam);
        List<Long> controls = new ArrayList<>();
        for (int i = 0; i < OFFSETS.length; i++) {
            double[] offset = OFFSETS[i];
            double[] direction = DIRECTIONS[i];
            ForceComponent part = state.construction.createForceComponent(beam.getID(), THRUSTER, THRUSTER_MASS, new Vec3(0, 0, 0), THRUSTER.massProperties(THRUSTER_MASS).inertia(), new Vec3(0, 0, 0), new Vec3(direction[0], direction[1], direction[2]), MAXIMUM_THRUST);
            part.setPosition(new Vec3(offset[0], offset[1], offset[2]));
            state.construction.registerForPhysics(part);
            state.construction.registerForCollision(part);
            for (int j = 0; j < 3; j++) {
                Vec3 local = j == 0 ? new Vec3(0, 0, 0) : j == 1 ? new Vec3(0.08, 0, 0) : new Vec3(0, 0.08, 0);
                Vec3 anchor = new Vec3(offset[0] + local.x, offset[1] + local.y, offset[2] + local.z);
                state.construction.createConnection(beam.getID(), part.getID(), anchor, local, Double.MAX_VALUE);
            }
            controls.add(part.getID().getValue());
        }
        return new ControlAssignment(beam.getID().getValue(), controls);
    }

    private static double distance(Vec3 a, Vec3 b) { return Math.hypot(Math.hypot(a.x - b.x, a.y - b.y), a.z - b.z); }

    private static double findAngle(GameState state, Vec3 center, double radius) {
        for (int attempt = 0; attempt < 10000; attempt++) {
            double angle = attempt * 2.399963229728653;
            Vec3 candidate = new Vec3(center.x + radius * Math.cos(angle), center.y + radius * Math.sin(angle), center.z);
            boolean clear = true;
            for (Component component : state.construction.getComponents()) {
                Vec3 position = new Vec3(0, 0, 0);
                ReferenceFrameTransform.resolveSpatial(component, state.universe, state.identities).getTranslation(position);
                if (new Vec3(position.x - candidate.x, position.y - candidate.y, position.z - candidate.z).length() < 20 + component.getGeometry().boundingRadius()) { clear = false; break; }
            }
            if (clear) for (CelestialBody body : state.universe.bodies) {
                if (distance(body.getUniverseCenterOfMassPosition(), candidate) < body.getRadius() + 20) { clear = false; break; }
            }
            if (clear) return angle;
        }
        throw new IllegalStateException("No clear starter orbit position found");
    }
}
