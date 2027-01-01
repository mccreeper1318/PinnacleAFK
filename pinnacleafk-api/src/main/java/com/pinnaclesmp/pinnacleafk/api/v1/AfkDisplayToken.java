package com.pinnaclesmp.pinnacleafk.api.v1;

import java.util.UUID;

/** Opaque capability for one surface of one session. Only the issued instance is valid. */
public interface AfkDisplayToken {

    UUID providerId();

    UUID registrationId();

    UUID playerId();

    UUID sessionId();

    UUID claimId();

    AfkSurface surface();
}
