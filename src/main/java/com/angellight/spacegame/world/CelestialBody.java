package com.angellight.spacegame.world;

import java.awt.Color;
import java.util.Objects;

import com.angellight.engine.Registry;
import com.angellight.engine.render.Renderable;

import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.CircleCollider;
import com.angellight.spacegame.render.BodyRenderable;

/**
 * Owns one celestial object's classification, geometry, and physical component.
 * Mass and motion live in PhysicalBody; celestial-specific systems will determine
 * the forces and mass changes applied to that component.
 */
public class CelestialBody {
    /** Identifies the creation preset without selecting a different physics implementation. */
    public enum Kind {
        STAR,
        PLANET,
        ASTEROID,
        MOON
    }

    private final Kind kind;
    private final double radius;
    private StarSystem starSystem;
    public final PhysicalBody physicalBody;
    /** Derived primary visual, centered on the owned body; not authoritative state to serialize. */
    public final BodyRenderable renderable;
    /** Owned visual components, including the primary body visual. */
    public final Registry<Renderable> renderables = new Registry<>();

    /** Creates its own unregistered physical body; inertial mass is in kilograms and radius in meters. */
    public CelestialBody(Kind kind, double mass, double radius) {
        this(kind, new PhysicalBody(mass), radius);
    }

    /**
     * Takes ownership of an unregistered physical component, allowing custom mass
     * getters. Supplies a radius-matched circle collider if none exists, retaining
     * an explicitly configured collider. The component must not be shared between entities.
     */
    public CelestialBody(Kind kind, PhysicalBody physicalBody, double radius) {
        this.kind = Objects.requireNonNull(kind, "kind cannot be null");
        requirePositiveFinite(radius, "radius");
        this.radius = radius;
        this.physicalBody = Objects.requireNonNull(physicalBody, "physicalBody cannot be null");
        if (physicalBody.getCollider() == null) {
            physicalBody.setCollider(new CircleCollider(radius));
        }
        renderable = new BodyRenderable(physicalBody.getPositionView(), radius, defaultColor(kind));
        renderables.add(renderable);
    }

    public Kind getKind() {
        return kind;
    }

    /** Returns the owning system, or null until this body is spawned. */
    public StarSystem getStarSystem() {
        return starSystem;
    }

    /** Records ownership for StarSystem.spawn without permitting automatic transfers. */
    void claimSystem(StarSystem starSystem) {
        Objects.requireNonNull(starSystem, "starSystem cannot be null");
        if (this.starSystem != null && this.starSystem != starSystem) {
            throw new IllegalStateException("Celestial body already belongs to another star system.");
        }
        this.starSystem = starSystem;
    }

    /** Returns the geometric radius in meters. */
    public double getRadius() {
        return radius;
    }

    /** Prepares this body's forces before the shared physics phase. */
    public void updateForces() {
        // TODO Prepare celestial-body forces once the simulation mechanics are defined.
        
    }

    private static void requirePositiveFinite(double value, String property) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(property + " must be finite.");
        }
        if (value <= 0) {
            throw new IllegalArgumentException(property + " must be positive.");
        }
    }

    private static Color defaultColor(Kind kind) {
        switch (kind) {
            case STAR:
                return Color.YELLOW;
            case PLANET:
                return Color.BLUE;
            case ASTEROID:
                return Color.GRAY;
            case MOON:
                return Color.LIGHT_GRAY;
            default:
                throw new IllegalArgumentException("Unsupported body kind: " + kind);
        }
    }
}
