package com.pinnaclesmp.pinnacleafk;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AfkToggleCooldownCommitTest {
    private final UUID id = UUID.randomUUID();
    private final Object player = new Object();
    private final AfkConnections<Object> connections = new AfkConnections<>();

    @Test
    void failedEntryAndDisabledCooldownDoNotConsumeToggle() {
        connections.join(id, player, 0);
        boolean detached = AfkDismount.attempt(() -> true, () -> {}, () -> {});
        connections.commitToggle(id, player, detached, 3, 1);
        assertNull(connections.lastToggle(id, player));
        connections.commitToggle(id, player, true, 0, 2);
        assertNull(connections.lastToggle(id, player));
        connections.commitToggle(id, player, true, 3, 3);
        connections.commitToggle(id, player, false, 3, 4);
        assertEquals(3L, connections.lastToggle(id, player).longValue());
    }

    @Test
    void quitAndReconnectIgnoreLateActivityCooldownAndDisconnect() {
        connections.join(id, player, 1);
        connections.commitToggle(id, player, true, 3, 2);
        assertTrue(connections.quit(id, player));
        connections.activity(id, player, 3);
        assertEquals(-1L, connections.lastActivity(id, player, -1));
        Object replacement = new Object();
        connections.join(id, replacement, 4);
        connections.activity(id, player, 5);
        connections.commitToggle(id, player, true, 3, 6);
        assertFalse(connections.quit(id, player));
        assertTrue(connections.current(id, replacement));
        assertNull(connections.lastToggle(id, replacement));
        assertEquals(4L, connections.lastActivity(id, replacement, -1));
        connections.clear();
        assertFalse(connections.current(id, replacement));
    }
}
