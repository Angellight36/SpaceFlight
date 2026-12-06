package com.angellight.spacegame.physics;

/** Reports a broken collision surface by persistent physical body IDs and the contact's compression demand. */
public record MaterialFailure(long bodyId, long otherBodyId, double requiredCompression, double availableCompression) { }
