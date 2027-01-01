package com.pinnaclesmp.pinnacleafk;

import java.util.UUID;

/** Immutable identity shared by an entry and its matching exit. Never retains a Player. */
record AfkSessionState(UUID providerId, UUID playerId, UUID sessionId, long entryRevision, Cause entryCause) {
    enum Cause {
        MANUAL, AUTOMATIC, STAFF_REMOVE, QUIT, DEATH, RESPAWN, WORLD_CHANGE,
        CONFIG_RELOAD, CORRECTION_FAILED, DISMOUNT_FAILED, SESSION_CLEANUP, PLUGIN_DISABLE
    }
}
