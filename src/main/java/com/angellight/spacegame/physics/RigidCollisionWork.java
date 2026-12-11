package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

/** Mutable counters for one authoritative rigid-collision reporting window. */
final class RigidCollisionWork {
    private long trajectoryChecks;
    private long sweepIterations;
    private long impactEvents;
    private long constraintIterations;
    private long frictionIterations;
    private long overlapCorrections;
    private long convergenceFailures;
    private long searchLimitHits;
    private long integrationSegments;

    void reset() {
        trajectoryChecks = sweepIterations = impactEvents = constraintIterations = frictionIterations = 0;
        overlapCorrections = convergenceFailures = searchLimitHits = integrationSegments = 0;
    }

    void trajectoryCheck() { trajectoryChecks++; }
    void sweepIteration() { sweepIterations++; }
    void impactEvent() { impactEvents++; }
    void constraintIteration() { constraintIterations++; }
    void frictionIteration() { frictionIterations++; }
    void overlapCorrection() { overlapCorrections++; }
    void convergenceFailure() { convergenceFailures++; }
    void searchLimitHit() { searchLimitHits++; }
    void integrationSegment() { integrationSegments++; }

    Snapshot snapshot() {
        return new Snapshot(trajectoryChecks, sweepIterations, impactEvents, constraintIterations, frictionIterations, overlapCorrections, convergenceFailures, searchLimitHits, integrationSegments);
    }

    /** Immutable counts gathered while one outer simulation update was advanced. */
    record Snapshot(long trajectoryChecks, long sweepIterations, long impactEvents, long constraintIterations, long frictionIterations, long overlapCorrections, long convergenceFailures, long searchLimitHits, long integrationSegments) { }
}
