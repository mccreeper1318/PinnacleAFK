package com.pinnaclesmp.pinnacleafk.api.v1;

/** Semantic API version, independent of the PinnacleAFK plugin release. */
public record ApiVersion(
    int major,
    int minor,
    int patch
) {}
