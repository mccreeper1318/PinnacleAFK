package com.pinnaclesmp.pinnacleafk.api.v1;

/** Reason for a committed transition, including silent cleanup. */
public enum AfkCause {
    MANUAL,
    AUTOMATIC,
    STAFF_REMOVE,
    QUIT,
    DEATH,
    RESPAWN,
    WORLD_CHANGE,
    CONFIG_RELOAD,
    CORRECTION_FAILED,
    DISMOUNT_FAILED,
    SESSION_CLEANUP,
    PLUGIN_DISABLE
}
