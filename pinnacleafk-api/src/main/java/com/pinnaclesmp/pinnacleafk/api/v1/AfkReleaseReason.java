package com.pinnaclesmp.pinnacleafk.api.v1;

/** Reason a renderer must withdraw its owned output. */
public enum AfkReleaseReason {
    AFK_ENDED,
    CONSUMER_RELEASED,
    CONSUMER_DISABLED,
    PROVIDER_DISABLED,
    CONFIG_CHANGED,
    OWNERSHIP_LOST,
    APPLY_FAILED,
    SESSION_REPLACED,
    PLAYER_UNAVAILABLE
}
