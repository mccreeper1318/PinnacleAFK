package com.pinnaclesmp.pinnacleafk;

/**
 * Owns one recovery attempt. A marker is returned only if the original session
 * still owns it and the marker is valid and actually attached.
 */
final class AfkDisplayRecovery {
    private AfkDisplayRecovery() {
    }

    interface Operations<T> {
        boolean isCurrent();

        boolean isUsable(T marker);

        boolean isAttached(T marker);

        boolean attach(T marker);

        T spawn();

        void refresh(T marker);

        void remove(T marker);
    }

    static <T> T recover(T existing, Operations<T> operations) {
        if (!operations.isCurrent()) {
            return null;
        }

        if (existing != null && retain(existing, operations)) {
            return existing;
        }

        // A failed attachment or a stale marker was removed before spawning a
        // replacement. Never spawn for a session invalidated by an event.
        if (!operations.isCurrent()) {
            return null;
        }

        T replacement = operations.spawn();
        return replacement != null && retain(replacement, operations) ? replacement : null;
    }

    private static <T> boolean retain(T marker, Operations<T> operations) {
        boolean retained = false;
        try {
            if (!operations.isCurrent() || !operations.isUsable(marker)) {
                return false;
            }
            if (!operations.isAttached(marker) && !operations.attach(marker)) {
                return false;
            }
            // Mount/spawn events may remove the marker, disable the feature, or
            // replace the player's AFK state. Verify attachment before retaining it.
            if (!operations.isCurrent() || !operations.isUsable(marker)
                    || !operations.isAttached(marker)) {
                return false;
            }

            operations.refresh(marker);
            retained = operations.isCurrent() && operations.isUsable(marker)
                    && operations.isAttached(marker);
            return retained;
        } finally {
            if (!retained) {
                operations.remove(marker);
            }
        }
    }
}
