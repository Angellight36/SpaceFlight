package com.angellight.spacegame.collision;

import java.util.List;
import java.util.Objects;

/** Associates one detected collidable pair with its temporary contact manifold. */
public record CollisionPair(Collidable first, Collidable second, List<Contact> contacts) {
    /** Keeps the pair association and contact collection immutable for this detection result. */
    public CollisionPair {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(second, "second");
        if (first == second) {
            throw new IllegalArgumentException("A collidable cannot form a pair with itself");
        }
        contacts = List.copyOf(contacts);
        if (contacts.isEmpty()) {
            throw new IllegalArgumentException("A collision pair must contain at least one contact");
        }
    }
}
