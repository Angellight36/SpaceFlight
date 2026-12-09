package com.angellight.spacegame.world;

import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.physics.StarterMaterials;
import com.angellight.spacegame.geometry.Circle;

/**
 * Builds independent celestial bodies from editable presets. Each preset call
 * creates a fresh factory; defaults are placeholder SI values rather than
 * astronomical measurements. Building validates configuration and leaves
 * hierarchy ownership and registration unchanged. A system-bound factory also
 * supports spawn(), which registers a new body with that system.
 */
public final class BodyFactory {
    private final CelestialBody.Kind kind;
    private final IDGenerator identification;
    private double mass;
    private double radius;
    private Vec2 position = new Vec2(0, 0);
    private Vec2 velocity = new Vec2(0, 0);
    private StarSystem spawnDestination;

    private BodyFactory(IDGenerator identification, CelestialBody.Kind kind, double mass, double radius) {
        this.identification = java.util.Objects.requireNonNull(identification, "identification");
        this.kind = kind;
        this.mass = mass;
        this.radius = radius;
    }

    /**
     * Selects a system for explicit spawning while reusing the standalone presets and builder.
     *
     * @param identification state-owned allocator for persistent IDs
     * @param starSystem destination system for bodies spawned by the factory
     * @return preset factory whose completed bodies can be registered with the selected system
     */
    public static SystemBodyFactory forSystem(IDGenerator identification, StarSystem starSystem) {
        return new SystemBodyFactory(identification, starSystem);
    }

    /**
     * Creates a standalone star builder with the starter mass and radius presets.
     *
     * @param identification state-owned allocator for persistent IDs
     * @return standalone builder initialized with star defaults
     */
    public static BodyFactory star(IDGenerator identification) {
        return new BodyFactory(identification, CelestialBody.Kind.STAR, 1000, 10);
    }

    /**
     * Creates a standalone planet builder with the starter mass and radius presets.
     *
     * @param identification state-owned allocator for persistent IDs
     * @return standalone builder initialized with planet defaults
     */
    public static BodyFactory planet(IDGenerator identification) {
        return new BodyFactory(identification, CelestialBody.Kind.PLANET, 10, 1);
    }

    /**
     * Creates a standalone asteroid builder with the starter mass and radius presets.
     *
     * @param identification state-owned allocator for persistent IDs
     * @return standalone builder initialized with asteroid defaults
     */
    public static BodyFactory asteroid(IDGenerator identification) {
        return new BodyFactory(identification, CelestialBody.Kind.ASTEROID, 0.01, 0.05);
    }

    /**
     * Selects moon defaults; this does not establish an orbital relationship.
     *
     * @param identification state-owned allocator for persistent IDs
     * @return standalone builder initialized with moon defaults
     */
    public static BodyFactory moon(IDGenerator identification) {
        return new BodyFactory(identification, CelestialBody.Kind.MOON, 1, 0.25);
    }

    /**
     * Replaces the configured mass in kilograms; the completed value is validated on build.
     *
     * @param mass inertial mass in kilograms
     * @return this builder, for further configuration
     */
    public BodyFactory mass(double mass) {
        this.mass = mass;
        return this;
    }

    /**
     * Adds a signed mass change in kilograms without changing previously built bodies.
     *
     * @param amount signed change to the configured mass in kilograms
     * @return this builder, for further configuration
     */
    public BodyFactory adjustMass(double amount) {
        mass += amount;
        return this;
    }

    /**
     * Replaces the geometric radius in meters; the completed value is validated on build.
     *
     * @param radius geometric radius in meters
     * @return this builder, for further configuration
     */
    public BodyFactory radius(double radius) {
        this.radius = radius;
        return this;
    }

    /**
     * Selects the initial physical position in meters.
     *
     * @param x initial x position in universe axes, in meters
     * @param y initial y position in universe axes, in meters
     * @return this builder, for further configuration
     */
    public BodyFactory position(double x, double y) {
        position = new Vec2(x, y);
        return this;
    }

    /**
     * Copies the initial physical position in meters.
     *
     * @param position initial position in universe axes, in meters
     * @return this builder, for further configuration
     */
    public BodyFactory position(Vec2 position) {
        return position(position.x, position.y);
    }

    /**
     * Selects the initial velocity in meters per second.
     *
     * @param x initial x velocity in universe axes, in m/s
     * @param y initial y velocity in universe axes, in m/s
     * @return this builder, for further configuration
     */
    public BodyFactory velocity(double x, double y) {
        velocity = new Vec2(x, y);
        return this;
    }

    /**
     * Copies the initial velocity in meters per second.
     *
     * @param velocity initial inertial velocity in m/s
     * @return this builder, for further configuration
     */
    public BodyFactory velocity(Vec2 velocity) {
        return velocity(velocity.x, velocity.y);
    }

    /**
     * Builds a new unregistered body; later factory edits affect only subsequent builds.
     *
     * @return a new configured body that has not been registered
     * @throws IllegalArgumentException if the configured mass or radius is invalid
     */
    public CelestialBody build() {
        CelestialBody body = new CelestialBody(identification, kind, mass, radius);
        body.physicalBody.setMassGeometry(new Circle(radius));
        StarterMaterials.configure(body);
        body.physicalBody.setPosition(position);
        body.physicalBody.setVelocity(velocity);
        return body;
    }

    /**
     * Builds and registers a new body; requires a preset obtained through forSystem().
     *
     * @return the newly built body after registering it with the selected system
     * @throws IllegalStateException if the builder has no destination system
     */
    public CelestialBody spawn() {
        if (spawnDestination == null) {
            throw new IllegalStateException("Use BodyFactory.forSystem(identification, starSystem) before calling spawn().");
        }
        return spawnDestination.spawn(build());
    }

    /** Selects the destination for a later spawn() call without registering a body. */
    BodyFactory setSpawnDestination(StarSystem starSystem) {
        if (starSystem.getIdentification() != identification) {
            throw new IllegalArgumentException("Factory and system must share an IDGenerator");
        }
        spawnDestination = starSystem;
        return this;
    }
}
