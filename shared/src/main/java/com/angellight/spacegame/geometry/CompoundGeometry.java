package com.angellight.spacegame.geometry;

import java.util.List;
import java.util.Objects;
import com.angellight.spacegame.math.InertiaTensor;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;

/** Union of placed shapes. Mass properties add child volumes, including any overlap. */
public record CompoundGeometry(List<Part> parts) implements Geometry {
    public CompoundGeometry {
        parts = List.copyOf(parts);
        if (parts.isEmpty()) throw new IllegalArgumentException("A compound needs at least one part");
    }

    @Override public double boundingRadius() {
        double radius = 0;
        for (Part part : parts) radius = Math.max(radius, part.position.length() + part.geometry.boundingRadius());
        return radius;
    }

    @Override public double support(Vec3 direction) {
        double result = Double.NEGATIVE_INFINITY;
        for (Part part : parts) result = Math.max(result, part.position.dot(direction) + part.geometry.support(part.rotation.inverseRotate(direction)));
        return result;
    }

    @Override public boolean contains(Vec3 point) {
        for (Part part : parts) {
            Vec3 local = new Vec3(point.x - part.position.x, point.y - part.position.y, point.z - part.position.z);
            part.rotation.inverseRotate(local, local);
            if (part.geometry.contains(local)) return true;
        }
        return false;
    }

    @Override public GeometryMassProperties massProperties(double mass) {
        Geometry.requireMass(mass);
        double volume = 0;
        Vec3 weighted = new Vec3(0, 0, 0);
        for (Part part : parts) {
            GeometryMassProperties child = part.geometry.massProperties(1);
            Vec3 center = part.transform(child.centerOfMass());
            volume += child.volume();
            weighted.set(weighted.x + center.x * child.volume(), weighted.y + center.y * child.volume(), weighted.z + center.z * child.volume());
        }
        Vec3 center = new Vec3(weighted.x / volume, weighted.y / volume, weighted.z / volume);
        double xx = 0, yy = 0, zz = 0, xy = 0, xz = 0, yz = 0;
        for (Part part : parts) {
            double childVolume = part.geometry.massProperties(1).volume();
            double childMass = mass * childVolume / volume;
            GeometryMassProperties child = part.geometry.massProperties(childMass);
            InertiaTensor inertia = child.inertia().rotated(part.rotation);
            Vec3 c = part.transform(child.centerOfMass());
            double x = c.x - center.x, y = c.y - center.y, z = c.z - center.z;
            xx += inertia.xx() + childMass * (y * y + z * z);
            yy += inertia.yy() + childMass * (x * x + z * z);
            zz += inertia.zz() + childMass * (x * x + y * y);
            xy += inertia.xy() - childMass * x * y;
            xz += inertia.xz() - childMass * x * z;
            yz += inertia.yz() - childMass * y * z;
        }
        return new GeometryMassProperties(volume, new Point(center.x, center.y, center.z), new InertiaTensor(xx, yy, zz, xy, xz, yz));
    }

    /** A child shape with a local pose. Accessors return copies of mutable math values. */
    public record Part(Geometry geometry, Vec3 position, Quaternion rotation) {
        public Part {
            Objects.requireNonNull(geometry, "geometry");
            position = new Vec3(position);
            rotation = new Quaternion(rotation);
        }

        @Override public Vec3 position() { return new Vec3(position); }
        @Override public Quaternion rotation() { return new Quaternion(rotation); }

        public Vec3 transform(Point point) {
            Vec3 result = rotation.rotate(point.vector());
            result.set(result.x + position.x, result.y + position.y, result.z + position.z);
            return result;
        }
    }
}
