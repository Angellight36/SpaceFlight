package com.angellight.spacegame.server;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.ID;
import com.angellight.spacegame.construction.Component;
import com.angellight.spacegame.construction.ForceComponent;
import com.angellight.spacegame.construction.PhysicalComponent;
import com.angellight.spacegame.geometry.GeometryMassProperties;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.Constants;
import com.angellight.spacegame.physics.KinematicTransform;
import com.angellight.spacegame.physics.ReferenceFrameTransform;
import com.angellight.spacegame.world.CelestialBody;

/** Creates independently registered components and point connections for a joining player. */
final class StarterSpawner {
    private static final OrientedBox BEAM = new OrientedBox(4, 0.5);
    private static final OrientedBox THRUSTER = new OrientedBox(0.5, 0.625);
    private static final double BEAM_MASS = 800;
    private static final double THRUSTER_MASS = 100;
    private static final double MAXIMUM_THRUST = 4000;

    private StarterSpawner() { }

    /** Returns control IDs, or null for environments without a planet. */
    static ControlAssignment spawn(GameState state) {
        CelestialBody planet = null;
        for (CelestialBody body : state.universe.bodies) {
            if (body.getKind() == CelestialBody.Kind.PLANET) {
                planet = body;
                break;
            }
        }
        if (planet == null) return null;
        Vec2 center = planet.getUniverseCenterOfMassPosition();
        double radius = 1.5 * planet.getRadius();
        double angle = findAngle(state, center, radius);
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        KinematicTransform planetMotion = new KinematicTransform();
        ReferenceFrameTransform.resolveKinematicToRoot(planet, state.identities, planetMotion);
        Angle2D planetOrientation = new Angle2D();
        planetMotion.getRotation(planetOrientation);
        Vec2 radial = planetOrientation.inverseRotate(new Vec2(radius * cos, radius * sin));
        Vec2 localCenter = planet.getCenterOfMass();
        Vec2 position = new Vec2(localCenter.x + radial.x, localCenter.y + radial.y);
        double speed = Math.sqrt(Constants.GravitationalConstant * planet.getGravitationalMass() / radius);
        Vec2 velocity = planetOrientation.inverseRotate(new Vec2(-speed * sin, speed * cos));
        double omega = planetMotion.getAngularVelocity();
        velocity.x += omega * radial.y;
        velocity.y -= omega * radial.x;
        Angle2D heading = new Angle2D(angle);
        heading.addHeading(planetOrientation.getCos(), -planetOrientation.getSin());

        GeometryMassProperties beamMass = BEAM.massProperties(BEAM_MASS);
        GeometryMassProperties thrusterMass = THRUSTER.massProperties(THRUSTER_MASS);
        PhysicalComponent beam = state.construction.createPhysicalComponent(planet.getID(), BEAM, BEAM_MASS, new Vec2(0, 0), beamMass.momentOfInertia());
        place(beam, position, velocity, heading, 0, 0);
        beam.setAngularVelocity(-omega);
        ForceComponent left = createThruster(state, beam.getID(), thrusterMass, -3);
        ForceComponent right = createThruster(state, beam.getID(), thrusterMass, 3);
        connect(state, beam, left, -3);
        connect(state, beam, right, 3);
        return new ControlAssignment(beam.getID().getValue(), left.getID().getValue(), right.getID().getValue());
    }

    private static ForceComponent createThruster(GameState state, ID parent, GeometryMassProperties mass, double offset) {
        ForceComponent component = state.construction.createForceComponent(parent, THRUSTER, THRUSTER_MASS, new Vec2(0, 0), mass.momentOfInertia(), new Vec2(0, 0), new Vec2(0, 1), MAXIMUM_THRUST);
        component.setPosition(new Vec2(offset, -BEAM.halfHeight() - THRUSTER.halfHeight()));
        return component;
    }

    private static void place(PhysicalComponent component, Vec2 position, Vec2 velocity, Angle2D heading, double x, double y) {
        Vec2 offset = heading.rotate(new Vec2(x, y));
        component.setPosition(new Vec2(position.x + offset.x, position.y + offset.y));
        component.setOrientation(heading);
        component.setVelocity(velocity);
    }

    private static void connect(GameState state, PhysicalComponent beam, ForceComponent thruster, double offset) {
        state.construction.registerForPhysics(beam);
        state.construction.registerForPhysics(thruster);
        state.construction.registerForCollision(beam);
        state.construction.registerForCollision(thruster);
        // Both attachment pairs use identical local spacing to preserve rigid geometry.
        for (double x : new double[] { -0.25, 0.25 }) {
            Vec2 beamPoint = new Vec2(offset + x, -BEAM.halfHeight());
            Vec2 thrusterPoint = new Vec2(x, THRUSTER.halfHeight());
            state.construction.createConnection(beam.getID(), thruster.getID(), beamPoint, thrusterPoint, Double.MAX_VALUE);
        }
    }

    private static double findAngle(GameState state, Vec2 center, double radius) {
        for (int attempt = 0; attempt < 10000; attempt++) {
            double angle = attempt * 2.399963229728653;
            double x = center.x + radius * Math.cos(angle);
            double y = center.y + radius * Math.sin(angle);
            boolean clear = true;
            for (Component component : state.construction.getComponents()) {
                Vec2 position = new Vec2(0, 0);
                var transform = ReferenceFrameTransform.resolveSpatial(component, state.universe, state.identities);
                transform.getTranslation(position);
                if (Math.hypot(position.x - x, position.y - y) < 20 + component.getGeometry().boundingRadius()) {
                    clear = false;
                    break;
                }
            }
            if (clear) {
                for (CelestialBody body : state.universe.bodies) {
                    Vec2 position = body.getUniverseCenterOfMassPosition();
                    if (Math.hypot(position.x - x, position.y - y) < body.getRadius() + 20) {
                        clear = false;
                        break;
                    }
                }
            }
            if (clear) return angle;
        }
        throw new IllegalStateException("No clear starter orbit position found");
    }
}
