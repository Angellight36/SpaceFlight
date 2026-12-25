package com.angellight.spacegame.physics;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.github.stephengold.joltjni.ClosestHitCollideShapeCollector;
import com.github.stephengold.joltjni.CollideShapeSettings;
import com.github.stephengold.joltjni.CollisionDispatch;
import com.github.stephengold.joltjni.Mat44;
import com.github.stephengold.joltjni.Quat;
import com.github.stephengold.joltjni.ShapeRefC;
import com.github.stephengold.joltjni.SubShapeIdCreator;

/** Runs an instantaneous Jolt overlap query in local coordinates without registering bodies. */
public final class JoltPlacement {
    private static final double ALLOWED_PENETRATION = 0.002;

    private JoltPlacement() { }

    /** Rejects penetration deeper than two millimeters. Exact surface contact is allowed. */
    public static void requireClear(GameState state, ImmutableReferenceFrame parent, Vec3 position, Quaternion rotation, Geometry geometry, PhysicalBody excluded) {
        JoltPhysicsRuntime.initialize();
        var zero = new Vec3(0, 0, 0);
        var scale = new com.github.stephengold.joltjni.Vec3(1, 1, 1);
        var pose = new SpatialTransform();
        var translation = new Vec3(0, 0, 0);
        var orientation = new Quaternion();
        try (ShapeRefC candidate = JoltShapeFactory.create(geometry, zero); Mat44 first = matrix(rotation, zero);
                var settings = new CollideShapeSettings(); var firstId = new SubShapeIdCreator(); var secondId = new SubShapeIdCreator()) {
            for (var collider : state.collidables) {
                if (collider == excluded)
                    continue;
                PhysicalBody body = collider;
                Geometry otherGeometry = collider.getCollider().getGeometry();
                ReferenceFrameTransform.resolveSpatial(body, parent, state.identities, pose);
                pose.getTranslation(translation);
                translation.set(translation.x - position.x, translation.y - position.y, translation.z - position.z);
                if (translation.length() > geometry.boundingRadius() + otherGeometry.boundingRadius())
                    continue;
                pose.getRotation(orientation);
                try (ShapeRefC other = JoltShapeFactory.create(otherGeometry, zero); Mat44 second = matrix(orientation, translation);
                        var hits = new ClosestHitCollideShapeCollector()) {
                    CollisionDispatch.sCollideShapeVsShape(candidate, other, scale, scale, first, second, firstId, secondId, settings, hits);
                    if (hits.hadHit()) {
                        try (var hit = hits.getHit()) {
                            if (hit.getPenetrationDepth() > ALLOWED_PENETRATION)
                                throw new IllegalArgumentException("Placement overlaps component or body #" + body.getID().getValue());
                        }
                    }
                }
            }
        }
    }

    private static Mat44 matrix(Quaternion rotation, Vec3 translation) {
        return Mat44.sRotationTranslation(new Quat((float) rotation.x(), (float) rotation.y(), (float) rotation.z(), (float) rotation.w()), new com.github.stephengold.joltjni.Vec3(translation.x, translation.y, translation.z));
    }
}
