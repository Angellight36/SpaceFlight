package com.angellight.spacegame.physics;

import com.angellight.spacegame.math.Vec3;

/**
 * Exposes a body's or subsystem's translational state for orbital initialization.
 * Values use SI units. Inertial mass is finite and positive; gravitational mass
 * is finite and may have either sign or be zero. Position/velocity snapshots are
 * independent of physical state and do not register simulation objects.
 */
public interface OrbitalBody {
    /** {@return inertial mass in kilograms, including all members of a subsystem} */
    double getMass();

    /**
     * Returns gravitational mass in kilograms. Implementations may determine it
     * independently; ordinary bodies use their current inertial mass by default.
     *
     * @return gravitational mass in kilograms used in attraction calculations
     */
    default double getGravitationalMass() {
        return getMass();
    }

    /** {@return the position, or inertial center of mass of a subsystem, in meters} */
    Vec3 getOrbitalPosition();

    /** {@return velocity, or inertial-mass-weighted subsystem velocity, in meters per second} */
    Vec3 getOrbitalVelocity();

    /**
     * Sets velocity without changing position. A subsystem applies one common
     * velocity change to its members, preserving their relative motion.
     *
     * @param velocity replacement inertial velocity in m/s
     */
    void setOrbitalVelocity(Vec3 velocity);
}
