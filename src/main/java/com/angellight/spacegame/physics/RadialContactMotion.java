package com.angellight.spacegame.physics;

/** Exact scalar motion on one compressive spring/dashpot branch under a constant external load. */
final class RadialContactMotion {
    private final double start;
    private final double speed;
    private final double free;
    private final double omega2;
    private final double decay;
    private final double equilibrium;
    private final double displacement;
    private final double frequency;
    private final double slow;
    private final double fast;

    /**
     * Initializes one linear contact branch from compression and closing speed, a constant free
     * acceleration, inverse effective mass, spring stiffness, preload and damping.
     */
    RadialContactMotion(double compression, double speed, double freeAcceleration, double inverseMass, double stiffness, double preload, double damping) {
        start = compression;
        this.speed = speed;
        free = freeAcceleration - inverseMass * preload;
        omega2 = inverseMass * stiffness;
        decay = 0.5 * inverseMass * damping;
        equilibrium = omega2 == 0 ? 0 : free / omega2;
        displacement = start - equilibrium;
        double omega = Math.sqrt(omega2);
        if (decay < omega) {
            frequency = Math.sqrt(omega - decay) * Math.sqrt(omega + decay);
            slow = fast = 0;
        } else {
            frequency = 0;
            double gap = Math.sqrt(decay - omega) * Math.sqrt(decay + omega);
            fast = -(decay + gap);
            slow = fast == 0 ? 0 : omega2 / fast;
        }
    }

    /** Returns compression and closing speed after {@code t} seconds without changing the initial state. */
    State at(double t) {
        if (t == 0) {
            return new State(start, speed);
        }
        if (omega2 == 0) {
            return new State(start + (speed + 0.5 * free * t) * t, speed + free * t);
        }
        double initialAcceleration = free - omega2 * start - 2 * decay * speed;
        double stiffnessTime = (omega2 * t) * t;
        double decayTime = 2 * decay * t;
        if (Math.max(Math.sqrt(stiffnessTime), decayTime) < 1e-3) {
            // Short-time expansion of the same ODE avoids subtracting a distant equilibrium.
            double d1 = speed * t;
            double d2 = (initialAcceleration * t) * t;
            double d3 = -stiffnessTime * d1 - decayTime * d2;
            double d4 = -stiffnessTime * d2 - decayTime * d3;
            double d5 = -stiffnessTime * d3 - decayTime * d4;
            return new State(start + d1 + d2 / 2 + d3 / 6 + d4 / 24 + d5 / 120, speed + (d2 + d3 / 2 + d4 / 6 + d5 / 24) / t);
        }
        if (frequency > 0) {
            double angle = frequency * t;
            double decayTerm = Math.exp(-decay * t);
            double cosine = Math.cos(angle);
            double sinc = angle == 0 ? t : Math.sin(angle) / frequency;
            double velocity = decayTerm * (speed * cosine + (initialAcceleration + decay * speed) * sinc);
            double compression = equilibrium + decayTerm * (displacement * cosine + (speed + decay * displacement) * sinc);
            return new State(compression, velocity);
        }
        if (Math.abs(slow - fast) <= Math.abs(slow) * 1e-8) {
            double coefficient = speed + decay * displacement;
            double e = Math.exp(-decay * t);
            return new State(equilibrium + e * (displacement + coefficient * t), e * (speed - decay * coefficient * t));
        }
        double fastTerm = (speed - slow * displacement) / (fast - slow);
        double slowTerm = displacement - fastTerm;
        double a = slowTerm * Math.exp(slow * t);
        double b = fastTerm * Math.exp(fast * t);
        return new State(equilibrium + a + b, slow * a + fast * b);
    }

    /**
     * The first turning point of a linear observable of displacement and speed.
     * Restricting a branch to this interval makes event roots monotone.
     */
    double firstTurn(double positionFactor, double velocityFactor, double horizon) {
        double initialAcceleration = free - omega2 * start - 2 * decay * speed;
        double initial = positionFactor * speed + velocityFactor * initialAcceleration;
        if (omega2 == 0) {
            double slope = positionFactor * free;
            double time = -initial / slope;
            return time > 0 && time < horizon ? time : horizon;
        }
        if (frequency > 0) {
            double offset = positionFactor * displacement + velocityFactor * speed;
            double coefficient = (-omega2 * offset - decay * initial) / frequency;
            if (initial == 0 && coefficient == 0) {
                return horizon;
            }
            double phase = Math.atan2(-initial, coefficient);
            if (phase <= 0) {
                phase += Math.PI;
            }
            if (phase > Math.PI) {
                phase -= Math.PI;
            }
            if (phase <= 1e-12) {
                phase += Math.PI;
            }
            return Math.min(horizon, phase / frequency);
        }
        double finalDerivative = derivative(at(horizon), positionFactor, velocityFactor);
        if (initial == 0 || (initial > 0) == (finalDerivative > 0) || finalDerivative == 0) {
            return horizon;
        }
        double lo = 0;
        double hi = horizon;
        for (int i = 0; i < 48; i++) {
            double mid = (lo + hi) * 0.5;
            if ((derivative(at(mid), positionFactor, velocityFactor) > 0) == (initial > 0)) {
                lo = mid;
            }
            else {
                hi = mid;
            }
        }
        return (lo + hi) * 0.5;
    }

    /** Evaluates the time derivative of a weighted compression-and-speed observable. */
    private double derivative(State state, double p, double v) {
        return p * state.speed() + v * (free - omega2 * state.compression() - 2 * decay * state.speed());
    }

    /** Compression in meters and its signed rate in meters per second at a sampled time. */
    record State(double compression, double speed) { }
}
