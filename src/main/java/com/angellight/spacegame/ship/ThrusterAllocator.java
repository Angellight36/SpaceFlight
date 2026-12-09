package com.angellight.spacegame.ship;

import java.util.List;
import java.util.Objects;

/** Allocates requested forward force and torque across bounded mounted thrusters. */
public final class ThrusterAllocator {
    /** Steering error receives this relative weight in the bounded wrench fit. */
    public static final double DEFAULT_STEERING_PRIORITY = 3;
    private static final int MAX_SWEEPS = 32;
    private final List<Thruster> thrusters;
    private final double steeringPriority;
    private final double totalCapacity;
    private final double torqueCapacity;
    private final double[] forceX;
    private final double[] forceY;
    private final double[] torque;
    private final double[] allocatedForces;
    private double allocatedTorque;

    /**
     * Creates an allocator for a fixed spacecraft thruster arrangement.
     *
     * @param thrusters ordered set of installed thrusters, defining the allocation indices
     */
    public ThrusterAllocator(List<Thruster> thrusters) {
        this(thrusters, DEFAULT_STEERING_PRIORITY);
    }

    /**
     * Creates an allocator with an explicit preference for steering authority.
     *
     * @param thrusters ordered set of installed thrusters, defining the allocation indices
     * @param steeringPriority positive finite weight for satisfying the requested steering torque
     * @throws IllegalArgumentException if the steering weight is nonpositive or nonfinite
     */
    public ThrusterAllocator(List<Thruster> thrusters, double steeringPriority) {
        this.thrusters = List.copyOf(Objects.requireNonNull(thrusters, "thrusters"));
        if (!Double.isFinite(steeringPriority) || steeringPriority <= 0) {
            throw new IllegalArgumentException("Steering priority must be positive and finite");
        }
        this.steeringPriority = steeringPriority;
        forceX = new double[this.thrusters.size()];
        forceY = new double[this.thrusters.size()];
        torque = new double[this.thrusters.size()];
        allocatedForces = new double[this.thrusters.size()];
        double total = 0;
        double positiveRotation = 0;
        double negativeRotation = 0;
        for (Thruster thruster : this.thrusters) {
            total += thruster.maximumThrust();
            double momentArm = thruster.mount().x() * thruster.direction().y() - thruster.mount().y() * thruster.direction().x();
            double availableTorque = thruster.maximumThrust() * momentArm;
            if (availableTorque > 0) {
                positiveRotation += availableTorque;
            }
            else {
                negativeRotation -= availableTorque;
            }
        }
        totalCapacity = total;
        torqueCapacity = Math.max(positiveRotation, negativeRotation);
        if (totalCapacity > 0) {
            for (int index = 0; index < this.thrusters.size(); index++) {
                Thruster thruster = this.thrusters.get(index);
                forceX[index] = thruster.direction().x() / totalCapacity;
                forceY[index] = thruster.direction().y() / totalCapacity;
                double momentArm = thruster.mount().x() * thruster.direction().y() - thruster.mount().y() * thruster.direction().x();
                torque[index] = torqueCapacity == 0 ? 0 : momentArm / torqueCapacity;
            }
        }
    }

    /**
     * Fits a feasible set of individual thrusts without exceeding any engine rating.
     *
     * @param requestedForwardForce requested force in newtons along the ship's local forward axis
     * @param requestedTorque requested signed steering torque about the center of mass, in N·m
     */
    public void allocate(double requestedForwardForce, double requestedTorque) {
        if (!Double.isFinite(requestedForwardForce) || requestedForwardForce < 0) {
            throw new IllegalArgumentException("Requested forward force must be finite and nonnegative");
        }
        if (!Double.isFinite(requestedTorque)) {
            throw new IllegalArgumentException("Requested torque must be finite");
        }
        if (totalCapacity == 0) {
            for (int index = 0; index < allocatedForces.length; index++) allocatedForces[index] = 0;
            allocatedTorque = 0;
            return;
        }

        double targetX = Math.min(requestedForwardForce, totalCapacity) / totalCapacity;
        double targetY = 0;
        double targetTorque = torqueCapacity == 0 ? 0 : clamp(requestedTorque, -torqueCapacity, torqueCapacity) / torqueCapacity;
        double remainingX = targetX;
        double remainingY = targetY;
        double remainingTorque = targetTorque;
        for (int index = 0; index < thrusters.size(); index++) {
            double share = targetX;
            allocatedForces[index] = Math.min(thrusters.get(index).maximumThrust(), share * thrusters.get(index).maximumThrust());
            remainingX -= forceX[index] * allocatedForces[index];
            remainingY -= forceY[index] * allocatedForces[index];
            remainingTorque -= torque[index] * allocatedForces[index];
        }

        for (int sweep = 0; sweep < MAX_SWEEPS; sweep++) {
            double largestChange = 0;
            for (int index = 0; index < thrusters.size(); index++) {
                double denominator = forceX[index] * forceX[index] + forceY[index] * forceY[index] + steeringPriority * torque[index] * torque[index];
                if (denominator == 0) {
                    continue;
                }
                double correction = (forceX[index] * remainingX + forceY[index] * remainingY + steeringPriority * torque[index] * remainingTorque) / denominator;
                Thruster thruster = thrusters.get(index);
                double nextForce = clamp(allocatedForces[index] + correction, 0, thruster.maximumThrust());
                double change = nextForce - allocatedForces[index];
                allocatedForces[index] = nextForce;
                remainingX -= forceX[index] * change;
                remainingY -= forceY[index] * change;
                remainingTorque -= torque[index] * change;
                largestChange = Math.max(largestChange, Math.abs(change));
            }
            if (largestChange <= Math.max(1, totalCapacity) * 1e-12) {
                break;
            }
        }

        double totalUsedThrust = 0;
        for (double force : allocatedForces) totalUsedThrust += force;
        double thrustLimit = Math.min(requestedForwardForce, totalCapacity);
        if (totalUsedThrust > thrustLimit && totalUsedThrust > 0) {
            double scale = thrustLimit / totalUsedThrust;
            for (int index = 0; index < allocatedForces.length; index++) allocatedForces[index] *= scale;
        }

        allocatedTorque = 0;
        for (int index = 0; index < thrusters.size(); index++) allocatedTorque += allocatedForces[index] * (thrusters.get(index).mount().x() * thrusters.get(index).direction().y() - thrusters.get(index).mount().y() * thrusters.get(index).direction().x());
    }

    /**
     * Returns the allocated force for the thruster at the supplied arrangement index.
     *
     * @param index zero-based thruster index in the configured arrangement
     * @return force allocated to the indexed thruster in the most recent solve, in newtons
     * @throws IndexOutOfBoundsException if the index is outside the configured thruster list
     */
    public double getAllocatedForce(int index) { return allocatedForces[index]; }

    /** {@return the achievable torque from the most recent allocation} */
    public double getAllocatedTorque() { return allocatedTorque; }

    /** {@return the arrangement's maximum possible absolute torque in newton-meters} */
    public double getTorqueCapacity() { return torqueCapacity; }

    private static double clamp(double value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }
}
