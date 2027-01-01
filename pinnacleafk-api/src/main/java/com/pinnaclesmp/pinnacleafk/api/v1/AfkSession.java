package com.pinnaclesmp.pinnacleafk.api.v1;

import java.util.Objects;
import java.util.UUID;

/** Stable identity of one committed entry. Revisions are scoped to the provider. */
public record AfkSession(
    UUID providerId,
    UUID playerId,
    UUID sessionId,
    long entryRevision,
    AfkCause entryCause
) {
    public AfkSession {
        Objects.requireNonNull(providerId, "providerId");
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(entryCause, "entryCause");
    }
}
