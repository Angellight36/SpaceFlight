package com.angellight.spacegame.physics;

import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Advances prepared motion through swept impacts without using the legacy compliant solver. */
public final class RigidCollisionAdvancer {
    private static final int MAX_IMPACTS_PER_INTERVAL = 4096;
    private static final int MAX_ZERO_TIME_IMPACTS = 128;

    private final PhysicsRegistry physics;
    private final RigidCollisionDetector detector = new RigidCollisionDetector();
    private final RigidCollisionResponse response = new RigidCollisionResponse();

    /** Why collision search stopped before the end of an interval, if it did. */
    public enum LimitReason { NONE, IMPACT_COUNT, NEAR_ZERO_TIME_EVENTS, DETECTOR_SEARCH, MULTIPLE }

    /**
     * Outcome for one interval. Any unchecked collision-search remainder was still advanced
     * under its prepared external loads, then force and torque accumulators were consumed.
     */
    public record AdvanceResult(int impactsApplied, LimitReason limitReason, double uncheckedCollisionSeconds) { }

    /** Creates an event advancer for one authoritative physical registry. */
    public RigidCollisionAdvancer(PhysicsRegistry physics) {
        this.physics = Objects.requireNonNull(physics, "physics");
    }

    /**
     * Consumes the already prepared forces over the full interval, splitting motion at each
     * earliest closing impact. Loads remain unchanged during every segment and are cleared once
     * the interval completes. Positive event times remain integrated even when they are
     * within the tolerance used to detect a chain of zero-time events.
     *
     * <p>Initial geometric overlaps are deliberately not depenetrated or impulsed during this
     * interval. Closing touches and future impacts receive one normal impulse; persistent support,
     * friction, and positional correction are not part of this step.</p>
     *
     * @return applied impacts and any interval advanced without further collision queries
     * @throws IllegalArgumentException if the duration is not positive and finite
     */
    public AdvanceResult advance(double duration) {
        if (!Double.isFinite(duration) || duration <= 0) {
            throw new IllegalArgumentException("Rigid collision interval must be positive and finite");
        }
        double remaining = duration;
        double timeTolerance = eventTimeTolerance(duration);
        int impacts = 0;
        int processedEvents = 0;
        int consecutiveNearZeroEvents = 0;
        double uncheckedCollisionSeconds = 0;
        LimitReason limitReason = LimitReason.NONE;
        Set<RigidCollisionDetector.BodyPair> ignoredPairs = new HashSet<>();
        while (remaining > 0) {
            Optional<RigidCollisionDetector.Contact> next;
            try {
                next = detector.earliestImpact(physics, remaining, ignoredPairs);
            } catch (RigidCollisionDetector.SearchLimitException failure) {
                limitReason = LimitReason.DETECTOR_SEARCH;
                uncheckedCollisionSeconds = remaining;
                physics.advancePrepared(remaining, false);
                remaining = 0;
                break;
            }
            if (next.isEmpty()) {
                physics.advancePrepared(remaining, false);
                remaining = 0;
                break;
            }
            if (processedEvents >= MAX_IMPACTS_PER_INTERVAL) {
                limitReason = LimitReason.IMPACT_COUNT;
                uncheckedCollisionSeconds = remaining;
                physics.advancePrepared(remaining, false);
                remaining = 0;
                break;
            }

            RigidCollisionDetector.Contact contact = next.get();
            double eventTime = contact.time();
            if (!Double.isFinite(eventTime) || eventTime < 0 || eventTime > remaining) {
                throw new IllegalStateException("Rigid collision detector returned an event outside the remaining interval");
            }
            boolean nearZeroTime = eventTime <= timeTolerance;
            if (nearZeroTime) {
                consecutiveNearZeroEvents++;
                if (consecutiveNearZeroEvents > MAX_ZERO_TIME_IMPACTS) {
                    limitReason = LimitReason.NEAR_ZERO_TIME_EVENTS;
                    uncheckedCollisionSeconds = remaining;
                    physics.advancePrepared(remaining, false);
                    remaining = 0;
                    break;
                }
            }
            if (eventTime > 0 && remaining - eventTime < remaining) {
                physics.advancePrepared(eventTime, false);
                remaining -= eventTime;
                ignoredPairs.clear();
            }
            if (!nearZeroTime) {
                consecutiveNearZeroEvents = 0;
            }

            RigidCollisionResponse.Result result = response.resolve(physics, contact);
            processedEvents++;
            if (result.applied()) {
                impacts++;
            } else {
                ignoredPairs.add(new RigidCollisionDetector.BodyPair(contact.a(), contact.b()));
            }
        }
        physics.clearPreparedForces();
        return new AdvanceResult(impacts, limitReason, uncheckedCollisionSeconds);
    }

    /** Uses relative interval precision so tiny caller-sized steps are not rounded to zero. */
    private static double eventTimeTolerance(double duration) {
        return Math.max(1e-12 * duration, 16 * Math.ulp(duration));
    }

}
