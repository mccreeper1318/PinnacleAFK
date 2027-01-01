package com.pinnaclesmp.pinnacleafk.api.v1;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Point-in-time, immutable set of active sessions keyed by player UUID. */
public record AfkSnapshot(
    UUID providerId,
    long revision,
    Map<UUID, AfkSession> sessions
) {
    public AfkSnapshot {
        Objects.requireNonNull(providerId, "providerId");
        sessions = Map.copyOf(sessions);
    }
}
