package com.angellight.spacegame.physics;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.math.VectorMath;

/**
 * A fixed grouping of existing orbital bodies, including nested systems. State
 * is calculated from live members; this grouping owns no physical body, force,
 * or visual and does not change simulation registration or system ownership.
 * Barycentric weights use inertial mass; gravitational mass is summed separately.
 */
public final class OrbitalSystem implements OrbitalBody {
    private final List<OrbitalBody> members;

    /**
     * Groups at least one body. Members must represent disjoint bodies; repeated
     * references, including overlap through nested OrbitalSystems, are rejected.
     * Membership is copied so callers cannot rewire the hierarchy afterward.
     *
     * @param members bodies that contribute their inertial and gravitational masses to this subsystem
     */
    public OrbitalSystem(OrbitalBody... members) {
        if (members.length == 0) {
            throw new IllegalArgumentException("An orbital system must contain at least one body");
        }
        this.members = List.of(members);
        Set<OrbitalBody> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (OrbitalBody member : this.members) {
            requireDistinctBodies(member, seen);
        }
    }

    /** Returns the sum of member inertial masses in kilograms, rejecting invalid or overflowing totals. */
    @Override
    public double getMass() {
        double mass = 0;
        for (OrbitalBody member : members) {
            double memberMass = member.getMass();
            if (!Double.isFinite(memberMass) || memberMass <= 0) {
                throw new IllegalStateException("Orbital body mass must be positive and finite");
            }
            mass += memberMass;
        }
        if (!Double.isFinite(mass)) {
            throw new IllegalStateException("Combined orbital mass must be finite");
        }
        return mass;
    }

    /** Returns the signed sum of members' gravitational masses, independently of barycentric weights. */
    @Override
    public double getGravitationalMass() {
        double mass = 0;
        for (OrbitalBody member : members) {
            mass += member.getGravitationalMass();
        }
        if (!Double.isFinite(mass)) {
            throw new IllegalStateException("Combined gravitational mass must be finite");
        }
        return mass;
    }

    /** Returns the members' inertial-mass-weighted center of mass in meters. */
    @Override
    public Vec3 getOrbitalPosition() {
        double mass = getMass();
        double x = 0;
        double y = 0;
        double z = 0;
        for (OrbitalBody member : members) {
            double weight = member.getMass() / mass;
            Vec3 position = member.getOrbitalPosition();
            x += position.x * weight;
            y += position.y * weight;
            z += position.z * weight;
        }
        return new Vec3(x, y, z);
    }

    /** Returns the members' inertial-mass-weighted average velocity in meters per second. */
    @Override
    public Vec3 getOrbitalVelocity() {
        double mass = getMass();
        double x = 0;
        double y = 0;
        double z = 0;
        for (OrbitalBody member : members) {
            double weight = member.getMass() / mass;
            Vec3 velocity = member.getOrbitalVelocity();
            x += velocity.x * weight;
            y += velocity.y * weight;
            z += velocity.z * weight;
        }
        return new Vec3(x, y, z);
    }

    /** Applies the same velocity delta recursively, preserving all internal relative velocities. */
    @Override
    public void setOrbitalVelocity(Vec3 velocity) {
        Vec3 delta = VectorMath.subtract(velocity, getOrbitalVelocity());
        for (OrbitalBody member : members) {
            member.setOrbitalVelocity(VectorMath.add(member.getOrbitalVelocity(), delta));
        }
    }

    /** Traverses nested systems and rejects duplicate leaf bodies by object identity. */
    private static void requireDistinctBodies(OrbitalBody member, Set<OrbitalBody> seen) {
        if (member instanceof OrbitalSystem system) {
            for (OrbitalBody child : system.members) {
                requireDistinctBodies(child, seen);
            }
        } else if (!seen.add(member)) {
            throw new IllegalArgumentException("An orbital body cannot occur twice in the same orbital system");
        }
    }
}
