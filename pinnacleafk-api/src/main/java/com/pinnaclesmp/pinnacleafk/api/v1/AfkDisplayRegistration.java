package com.pinnaclesmp.pinnacleafk.api.v1;

import java.util.Optional;
import java.util.UUID;

/** Server-thread claim handle. Closing it releases all claims and is idempotent. */
public interface AfkDisplayRegistration
        extends AutoCloseable {

    UUID registrationId();

    boolean isActive();

    /** Idempotent for the current owner. A disabled indicator cannot be acquired. */
    Optional<AfkDisplayToken> acquire(
        AfkSession session,
        AfkSurface surface
    );

    boolean owns(AfkDisplayToken token);

    /** Revalidate ownership before applying changes. Reject disabled surfaces. */
    boolean refresh(AfkDisplayToken token);

    /** Return false on stale or repeated release without touching the presentation. */
    boolean release(AfkDisplayToken token);

    void reconcile(UUID playerId);

    @Override
    void close();
}
