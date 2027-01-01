package com.pinnaclesmp.pinnacleafk.api.v1;

/** Synchronous server-thread callbacks. Track rollback state before the first mutation. */
public interface AfkDisplayRenderer {

    /** Check capability without changing any output. */
    boolean canRender(
        AfkSession session,
        AfkSurface surface
    );

    /** Finish the write synchronously. Provisional authority lasts only for this call. */
    boolean apply(
        AfkSession session,
        AfkDisplayToken token
    );

    /** Verify actual presentation and ownership, including viewer-specific state. */
    boolean stillOwns(
        AfkDisplayToken token
    );

    /** Idempotent cleanup only, including partial writes after a token was revoked. */
    void withdraw(
        AfkDisplayToken token,
        AfkReleaseReason reason
    );
}
