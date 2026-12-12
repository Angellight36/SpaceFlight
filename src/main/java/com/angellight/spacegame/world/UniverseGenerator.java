package com.angellight.spacegame.world;

import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.math.VectorMath;
import com.angellight.spacegame.physics.Constants;
import com.angellight.spacegame.physics.OrbitalBody;
import com.angellight.spacegame.physics.OrbitalSystem;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.client.render.RenderableRegistry;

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
         * Populates the hierarchy and registers entities' PhysicalBody instances and
         * visuals.
         *
         * @param identification state-owned allocator for persistent IDs
         * @param universe existing universe to populate with the startup hierarchy
         * @param physicsRegistry authoritative registry in which celestial bodies are registered
         * @param renderables client render registry for bodies created in this world
         * @throws IllegalArgumentException if the universe and physical registry do not share the supplied
         *     allocator
         */
        public static void generate(IDGenerator identification, Universe universe, PhysicsRegistry physicsRegistry, RenderableRegistry renderables) {
                generate(identification, universe, physicsRegistry, renderables, SimulationEnvironment.SOLAR_SYSTEM);
        }

        /**
         * Populates only the selected startup contents; no environment changes the ongoing physics pipeline.
         *
         * @param identification state-owned allocator for persistent IDs
         * @param universe existing universe to populate with the startup hierarchy
         * @param physicsRegistry authoritative registry in which celestial bodies are registered
         * @param renderables client render registry for bodies created in this world
         * @param environment startup contents to generate
         * @throws IllegalArgumentException if the universe and physical registry do not share the supplied
         *     allocator
         */
        public static void generate(IDGenerator identification, Universe universe, PhysicsRegistry physicsRegistry, RenderableRegistry renderables, SimulationEnvironment environment) {
                generateContents(identification, universe, physicsRegistry, renderables, environment);
        }

        /**
         * Creates identical physical startup contents without a render registry or desktop host.
         *
         * @param identification state-owned allocator for persistent IDs
         * @param universe existing universe to populate with the startup hierarchy
         * @param physicsRegistry authoritative registry in which celestial bodies are registered
         * @param environment startup contents to generate
         * @throws IllegalArgumentException if the universe and physical registry do not share the supplied
         *     allocator
         */
        public static void generate(IDGenerator identification, Universe universe, PhysicsRegistry physicsRegistry, SimulationEnvironment environment) {
                generateContents(identification, universe, physicsRegistry, null, environment);
        }

        private static void generateContents(IDGenerator identification, Universe universe, PhysicsRegistry physicsRegistry, RenderableRegistry renderables, SimulationEnvironment environment) {
                java.util.Objects.requireNonNull(environment, "environment");
                if (universe.getIdentification() != identification || physicsRegistry.getIdentification() != identification) {
                    throw new IllegalArgumentException("Universe and physics registry must share the supplied IDGenerator");
                }
                if (environment == SimulationEnvironment.EMPTY_SPACE || environment == SimulationEnvironment.COMBAT_TEST) {
                        return;
                }
                // TODO Replace the starter system with complete universe generation.
                StarSystem starSystem = renderables == null ? new StarSystem(identification, physicsRegistry) : new StarSystem(identification, physicsRegistry, renderables);
                universe.starSystems.add(starSystem);
                SystemBodyFactory bodies = BodyFactory.forSystem(identification, starSystem);
                if (environment == SimulationEnvironment.SINGLE_PLANET) {
                        spawnStarterPlanet(bodies, 0);
                        return;
                }
                CelestialBody star = bodies.star().mass(1e24).radius(1e7).spawn();
                CelestialBody planet = spawnStarterPlanet(bodies, 1e8);
                CelestialBody moon = bodies.moon().mass(1e17).radius(1.5e5).position(1.02e8, 0).spawn();
                configureRotation(star);
                configureRotation(moon);
                initOrbit(planet.physicalBody, moon.physicalBody);
                OrbitalSystem planetMoonSystem = new OrbitalSystem(planet.physicalBody, moon.physicalBody);
                initOrbit(star.physicalBody, planetMoonSystem);
                OrbitalSystem wholeSystem = new OrbitalSystem(star.physicalBody, planetMoonSystem);
                wholeSystem.setVelocity(new Vec2(0, 0));
                planet.physicalBody.setReferenceFrame(star.physicalBody.getCoordinateFrame());
                moon.physicalBody.setReferenceFrame(planet.physicalBody.getCoordinateFrame());
        }

        private static CelestialBody spawnStarterPlanet(SystemBodyFactory bodies, double x) {
                CelestialBody planet = bodies.planet().mass(STARTER_PLANET_MASS).radius(STARTER_PLANET_RADIUS).position(x, 0).spawn();
                configureRotation(planet);
                return planet;
        }

        /** Preserves the starter system's disk inertia and one-day planet/moon spin. */
        private static void configureRotation(CelestialBody body) {
                double radius = body.getRadius();
                body.physicalBody.setMomentOfInertia(0.5 * body.physicalBody.getMass() * radius * radius);
                if (body.getKind() == CelestialBody.Kind.PLANET || body.getKind() == CelestialBody.Kind.MOON) {
                        body.physicalBody.setAngularVelocity(2 * Math.PI / 86_400);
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
                Vec2 displacement = VectorMath.subtract(child.getPosition(), parent.getPosition());
                double distance = VectorMath.length(displacement);
                if (!Double.isFinite(distance) || distance <= 0) {
                        throw new IllegalArgumentException("Orbital centers must have a positive finite separation");
                }
                Vec2 direction = VectorMath.normalize(displacement);

                double orbitalSpeed = Math.sqrt(Constants.GravitationalConstant
                                * (parentGravitationalMass + childGravitationalMass) / distance);

                Vec2 orbitalVelocity = new Vec2(-direction.y * orbitalSpeed, direction.x * orbitalSpeed);

                Vec2 velocity = VectorMath.add(parent.getVelocity(), orbitalVelocity);
                child.setVelocity(velocity);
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
