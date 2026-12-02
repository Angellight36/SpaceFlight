package com.angellight.spacegame.world;

import com.angellight.spacegame.math.Vec2;

/**
 * Builds independent celestial bodies from editable presets. Each preset call
 * creates a fresh factory; defaults are placeholder SI values rather than
 * astronomical measurements. Building validates configuration and leaves
 * hierarchy ownership and registration unchanged. A system-bound factory also
 * supports spawn(), which registers a new body with that system.
 */
public final class BodyFactory {
    private final CelestialBody.Kind kind;
    private double mass;
    private double radius;
    private Vec2 position = new Vec2(0, 0);
    private Vec2 velocity = new Vec2(0, 0);
    private StarSystem spawnDestination;

    private BodyFactory(CelestialBody.Kind kind, double mass, double radius) {
        this.kind = kind;
        this.mass = mass;
        this.radius = radius;
    }

    /** Selects a system for explicit spawning while reusing the standalone presets and builder. */
    public static SystemBodyFactory forSystem(StarSystem starSystem) {
        return new SystemBodyFactory(starSystem);
    }

    public static BodyFactory star() {
        return new BodyFactory(CelestialBody.Kind.STAR, 1000, 10);
    }

    public static BodyFactory planet() {
        return new BodyFactory(CelestialBody.Kind.PLANET, 10, 1);
    }

    public static BodyFactory asteroid() {
        return new BodyFactory(CelestialBody.Kind.ASTEROID, 0.01, 0.05);
    }

    /** Selects moon defaults; this does not establish an orbital relationship. */
    public static BodyFactory moon() {
        return new BodyFactory(CelestialBody.Kind.MOON, 1, 0.25);
    }

    /** Replaces the configured mass in kilograms; the completed value is validated on build. */
    public BodyFactory mass(double mass) {
        this.mass = mass;
        return this;
    }

    /** Adds a signed mass change in kilograms without changing previously built bodies. */
    public BodyFactory adjustMass(double amount) {
        mass += amount;
        return this;
    }

    /** Replaces the geometric radius in meters; the completed value is validated on build. */
    public BodyFactory radius(double radius) {
        this.radius = radius;
        return this;
    }

    /** Selects the initial physical position in meters. */
    public BodyFactory position(double x, double y) {
        position = new Vec2(x, y);
        return this;
    }

    /** Copies the initial physical position in meters. */
    public BodyFactory position(Vec2 position) {
        return position(position.x, position.y);
    }

    /** Selects the initial velocity in meters per second. */
    public BodyFactory velocity(double x, double y) {
        velocity = new Vec2(x, y);
        return this;
    }

    /** Copies the initial velocity in meters per second. */
    public BodyFactory velocity(Vec2 velocity) {
        return velocity(velocity.x, velocity.y);
    }

    /** Builds a new unregistered body; later factory edits affect only subsequent builds. */
    public CelestialBody build() {
        CelestialBody body = new CelestialBody(kind, mass, radius);
        body.physicalBody.setPosition(position);
        body.physicalBody.setVelocity(velocity);
        return body;
    }

    /** Builds and registers a new body; requires a preset obtained through forSystem(). */
    public CelestialBody spawn() {
        if (spawnDestination == null) {
            throw new IllegalStateException("Use BodyFactory.forSystem(starSystem) before calling spawn().");
        }
        return spawnDestination.spawn(build());
    }

    /** Selects the destination for a later spawn() call without registering a body. */
    BodyFactory setSpawnDestination(StarSystem starSystem) {
        spawnDestination = starSystem;
        return this;
    }
}
