package com.pinnaclesmp.pinnacleafk.api.v1;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.Objects;
import java.util.UUID;

/** Fired synchronously after removal and cleanup, even when the player is unavailable. */
public final class PlayerLeaveAfkEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();

    private final AfkSession session;
    private final long revision;
    private final AfkCause cause;

    public PlayerLeaveAfkEvent(AfkSession session, long revision, AfkCause cause) {
        this.session = Objects.requireNonNull(session, "session");
        this.revision = revision;
        this.cause = Objects.requireNonNull(cause, "cause");
    }

    public UUID getProviderId() {
        return session.providerId();
    }

    public UUID getPlayerId() {
        return session.playerId();
    }

    public UUID getSessionId() {
        return session.sessionId();
    }

    public long getRevision() {
        return revision;
    }

    public AfkCause getCause() {
        return cause;
    }

    public AfkSession getSession() {
        return session;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
