package com.angellight.spacegame.physics;

/** A resolved branch transform and its private workspace for another branch and a single parent link. */
abstract class TransformAccumulator<T extends TransformAccumulator<T>> {
    private T targetBranch;
    private T parentLink;

    final T targetBranch() {
        if (targetBranch == null) {
            targetBranch = emptyTransform();
        }
        return targetBranch;
    }

    final T parentLink() {
        if (parentLink == null) {
            parentLink = emptyTransform();
        }
        return parentLink;
    }

    abstract T emptyTransform();

    abstract void setIdentity();

    abstract void readLink(ImmutableReferenceFrame frame);

    abstract void prepend(T parent);

    abstract void expressIn(T target);
}
