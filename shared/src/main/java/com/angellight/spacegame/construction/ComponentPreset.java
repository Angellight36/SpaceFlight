package com.angellight.spacegame.construction;

import com.angellight.spacegame.geometry.Box;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.Sphere;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.ID;

/** Immutable sandbox catalog. Components retain their actual geometry and mass independently. */
public enum ComponentPreset {
    BEAM("Beam", new Box(1, 0.2, 0.2), 80),
    PLATE("Plate", new Box(0.5, 0.1, 0.5), 30),
    BLOCK("Block", new Box(0.5, 0.5, 0.5), 60),
    SPHERE("Sphere", new Sphere(0.5), 45),
    THRUSTER("Thruster", new Box(0.2, 0.3, 0.2), 20),
    STRUT("Strut", new Box(0.2, 0.2, 0.5), 35);

    private final String label;
    private final Geometry geometry;
    private final double mass;

    ComponentPreset(String label, Geometry geometry, double mass) {
        this.label = label;
        this.geometry = geometry;
        this.mass = mass;
    }

    public String label() { return label; }
    public Geometry geometry() { return geometry; }

    /** Instantiates a component in the supplied frame. The caller enrolls it after placement validation. */
    public PhysicalComponent create(ConstructionRegistry registry, ID parent) {
        var properties = geometry.massProperties(mass);
        Vec3 center = properties.centerOfMass().vector();
        if (this == THRUSTER)
            return registry.createForceComponent(parent, geometry, mass, center, properties.inertia(), new Vec3(0, 0, 0), new Vec3(0, 1, 0), 1000);
        return registry.createPhysicalComponent(parent, geometry, mass, center, properties.inertia());
    }
}
