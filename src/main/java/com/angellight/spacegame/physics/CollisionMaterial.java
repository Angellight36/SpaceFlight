package com.angellight.spacegame.physics;

/** Normal contact properties. Stiffness is N/m, damping is N·s/m, and compression is in meters. */
public record CollisionMaterial(double stiffness, double damping, double maxCompression, boolean breakable, double restitution) {
    /** The legacy rigid, inelastic surface. */
    public static final CollisionMaterial RIGID = new CollisionMaterial(0, 0, 0, false, 0);

    public CollisionMaterial {
        if (!Double.isFinite(stiffness) || stiffness < 0 || !Double.isFinite(damping) || damping < 0) {
            throw new IllegalArgumentException("Stiffness and damping must be finite and nonnegative");
        }
        if (!Double.isFinite(maxCompression) || maxCompression < 0 || (maxCompression > 0 && stiffness == 0)) {
            throw new IllegalArgumentException("Compression must be finite and nonnegative, with positive stiffness for a deformable surface");
        }
        if (!Double.isFinite(restitution) || restitution < 0 || restitution > 1) {
            throw new IllegalArgumentException("Restitution must be between zero and one");
        }
    }
}
