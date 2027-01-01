package com.pinnaclesmp.pinnacleafk;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** A delayed chat or quit from an old connection must never affect a reconnect. */
final class AfkConnections<C> {
    private static final class Clock<C> {
        final C connection;
        volatile long activity;
        Long toggle;

        Clock(C connection, long now) {
            this.connection = connection;
            activity = now;
        }
    }

    private final ConcurrentHashMap<UUID, Clock<C>> clocks = new ConcurrentHashMap<>();

    void join(UUID id, C connection, long now) {
        clocks.put(id, new Clock<>(connection, now));
    }

    boolean current(UUID id, C connection) {
        Clock<C> clock = clocks.get(id);
        return clock != null && clock.connection == connection;
    }

    boolean quit(UUID id, C connection) {
        Clock<C> clock = clocks.get(id);
        return clock != null && clock.connection == connection && clocks.remove(id, clock);
    }

    // The only operation also called from asynchronous chat. Never create an offline clock.
    void activity(UUID id, C connection, long now) {
        Clock<C> clock = clocks.get(id);
        if (clock != null && clock.connection == connection) {
            clock.activity = now;
        }
    }

    long lastActivity(UUID id, C connection, long fallback) {
        Clock<C> clock = clocks.get(id);
        return clock != null && clock.connection == connection ? clock.activity : fallback;
    }

    Long lastToggle(UUID id, C connection) {
        Clock<C> clock = clocks.get(id);
        return clock != null && clock.connection == connection ? clock.toggle : null;
    }

    void commitToggle(UUID id, C connection, boolean changed, int cooldownSeconds, long now) {
        Clock<C> clock = clocks.get(id);
        if (changed && cooldownSeconds > 0 && clock != null && clock.connection == connection) {
            clock.toggle = now;
        }
    }

    void clear() {
        clocks.clear();
    }
}
