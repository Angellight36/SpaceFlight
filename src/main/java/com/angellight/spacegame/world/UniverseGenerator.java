package com.angellight.spacegame.world;

import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.math.VectorMath;
import com.angellight.spacegame.physics.Constants;
import com.angellight.spacegame.physics.OrbitalBody;
import com.angellight.spacegame.physics.OrbitalSystem;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.physics.StarterMaterials;
import com.angellight.spacegame.render.RenderableRegistry;

/**
 * Populates new-game contents before simulation begins; adopting existing state
 * never invokes generation.
 */
public class UniverseGenerator {
        public static final double STARTER_PLANET_MASS = 1e21;
        public static final double STARTER_PLANET_RADIUS = 5e5;

        /**
         * Populates the hierarchy and registers entities' PhysicalBody instances and
         * visuals.
         */
        public static void generate(IDGenerator identification, Universe universe, PhysicsRegistry physicsRegistry, RenderableRegistry renderables) {
                generate(identification, universe, physicsRegistry, renderables, SimulationEnvironment.SOLAR_SYSTEM);
        }

        /** Populates only the selected startup contents; no environment changes the ongoing physics pipeline. */
        public static void generate(IDGenerator identification, Universe universe, PhysicsRegistry physicsRegistry, RenderableRegistry renderables, SimulationEnvironment environment) {
                generateContents(identification, universe, physicsRegistry, renderables, environment);
        }

        /** Creates identical physical startup contents without a render registry or desktop host. */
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
                StarterMaterials.configureRotation(star);
                StarterMaterials.configureRotation(moon);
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
                StarterMaterials.configureRotation(planet);
                return planet;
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
         * @throws IllegalArgumentException if reported masses are unsupported, the centers coincide, or separation is not finite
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
