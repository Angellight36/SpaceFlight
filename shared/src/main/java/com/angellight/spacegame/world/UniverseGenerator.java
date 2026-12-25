package com.angellight.spacegame.world;

import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.math.VectorMath;
import com.angellight.spacegame.physics.Constants;
import com.angellight.spacegame.physics.OrbitalBody;
import com.angellight.spacegame.physics.OrbitalSystem;

/**
 * Populates new-game contents before simulation begins; adopting existing state
 * never invokes generation.
 */
public class UniverseGenerator {
        /** Inertial mass of the default generated planet in kilograms. */
        public static final double STARTER_PLANET_MASS = 1e21;
        /** Surface radius of the default generated planet in meters. */
        public static final double STARTER_PLANET_RADIUS = 5e5;

        /**
         * Populates the selected startup universe and registers its physical bodies.
         *
         * @param identification state-owned allocator for persistent IDs
         * @param universe existing universe to populate with startup celestial bodies
         * @param environment startup contents to generate
         * @throws IllegalArgumentException if the universe does not share the supplied allocator
         */
        public static void generate(IDGenerator identification, Universe universe, SimulationEnvironment environment) {
                java.util.Objects.requireNonNull(environment, "environment");
                if (universe.getIdentification() != identification) {
                    throw new IllegalArgumentException("Universe must share the supplied IDGenerator");
                }
                if (environment == SimulationEnvironment.EMPTY_SPACE || environment == SimulationEnvironment.COMBAT_TEST) {
                        return;
                }
                // TODO Replace the starter bodies with complete universe generation.
                if (environment == SimulationEnvironment.SINGLE_PLANET) {
                        spawnStarterPlanet(identification, universe, 0);
                        return;
                }
                CelestialBody star = BodyFactory.star(identification).mass(1e24).radius(1e7).spawn(universe);
                CelestialBody planet = spawnStarterPlanet(identification, universe, 1e8);
                CelestialBody moon = BodyFactory.moon(identification).mass(1e17).radius(1.5e5).position(1.02e8, 0, 0).spawn(universe);
                universe.registerForCollision(star);
                universe.registerForCollision(moon);
                configureRotation(star);
                configureRotation(moon);
                initOrbit(planet, moon);
                OrbitalSystem planetMoonSystem = new OrbitalSystem(planet, moon);
                initOrbit(star, planetMoonSystem);
                OrbitalSystem wholeOrbit = new OrbitalSystem(star, planetMoonSystem);
                wholeOrbit.setOrbitalVelocity(new Vec3(0, 0, 0));
                planet.changeParentID(star.getID(), universe.getIdentityRegistry());
                moon.changeParentID(planet.getID(), universe.getIdentityRegistry());
        }

        private static CelestialBody spawnStarterPlanet(IDGenerator identification, Universe universe, double x) {
                CelestialBody planet = BodyFactory.planet(identification).mass(STARTER_PLANET_MASS).radius(STARTER_PLANET_RADIUS).position(x, 0, 0).spawn(universe);
                universe.registerForCollision(planet);
                configureRotation(planet);
                return planet;
        }

        /** Assigns the starter planets a one-day rotation about the local Z axis. */
        private static void configureRotation(CelestialBody body) {
                if (body.getKind() == CelestialBody.Kind.PLANET || body.getKind() == CelestialBody.Kind.MOON) {
                        body.setAngularVelocity(new Vec3(0, 0, 2 * Math.PI / 86_400));
                }
        }

        /**
         * Sets the child's circular, counterclockwise velocity relative to the
         * parent's current velocity, using their centers of mass and combined mass.
         * The parent is unchanged. A subsystem child shifts as a whole, preserving
         * internal orbits. Initialize inner pairs first; the outermost aggregate
         * can then be set to zero velocity to remove overall barycentric drift.
         * This helper treats each argument as a point at its barycenter and only
         * supports arguments reporting equal positive inertial/gravitational mass;
         * it does not initialize exotic gravitational configurations.
         *
         * @param parent primary body or subsystem providing the initial orbital center and translational velocity
         * @param child body or subsystem whose initial inertial velocity will be set
         * @throws IllegalArgumentException if orbital centers are coincident or nonfinite, or the bodies do not
         *     have supported mass ratios
         */
        public static void initOrbit(OrbitalBody parent, OrbitalBody child) {
                double parentGravitationalMass = requireOrdinaryMass(parent);
                double childGravitationalMass = requireOrdinaryMass(child);
                Vec3 displacement = VectorMath.subtract(child.getOrbitalPosition(), parent.getOrbitalPosition());
                double distance = VectorMath.length(displacement);
                if (!Double.isFinite(distance) || distance <= 0) {
                        throw new IllegalArgumentException("Orbital centers must have a positive finite separation");
                }
                Vec3 direction = VectorMath.normalize(displacement);

                double orbitalSpeed = Math.sqrt(Constants.GravitationalConstant * (parentGravitationalMass + childGravitationalMass) / distance);

                // Choose a stable orbital plane for the initial circular orbit.
                Vec3 normal = Math.abs(direction.z) < 0.9 ? new Vec3(0, 0, 1) : new Vec3(0, 1, 0);
                Vec3 orbitalVelocity = VectorMath.scale(VectorMath.normalize(VectorMath.cross(normal, direction)), orbitalSpeed);

                Vec3 velocity = VectorMath.add(parent.getOrbitalVelocity(), orbitalVelocity);
                child.setOrbitalVelocity(velocity);
        }

        private static double requireOrdinaryMass(OrbitalBody body) {
                double inertialMass = body.getMass();
                double gravitationalMass = body.getGravitationalMass();
                if (!Double.isFinite(inertialMass) || inertialMass <= 0) {
                        throw new IllegalArgumentException("Orbital initialization requires positive finite inertial mass");
                }
                if (!Double.isFinite(gravitationalMass) || gravitationalMass != inertialMass) {
                        throw new IllegalArgumentException("Circular orbital initialization requires equal positive inertial and gravitational masses; exotic configurations are unsupported");
                }
                return gravitationalMass;
        }
}
