package com.pinnaclesmp.pinnacleafk.api.v1;

import org.bukkit.event.Cancellable;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ApiContractTest {
    private final AfkSession session = new AfkSession(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 7L, AfkCause.AUTOMATIC
    );

    @Test
    void snapshotIsAnImmutablePointInTimeCopy() {
        var original = new HashMap<UUID, AfkSession>();
        original.put(session.playerId(), session);
        var snapshot = new AfkSnapshot(session.providerId(), 9L, original);
        original.clear();

        assertSame(session, snapshot.sessions().get(session.playerId()));
        assertEquals(session.providerId(), snapshot.providerId());
        assertEquals(9L, snapshot.revision());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.sessions().clear());
    }

    @Test
    void eventsAreSynchronousIndependentAndNonCancellable() {
        var enter = new PlayerEnterAfkEvent(session, session.entryRevision(), session.entryCause());
        var leave = new PlayerLeaveAfkEvent(session, 10L, AfkCause.STAFF_REMOVE);
        assertFalse(enter.isAsynchronous());
        assertFalse(leave.isAsynchronous());
        assertFalse(Cancellable.class.isInstance(enter));
        assertFalse(Cancellable.class.isInstance(leave));
        assertSame(PlayerEnterAfkEvent.getHandlerList(), enter.getHandlers());
        assertSame(PlayerLeaveAfkEvent.getHandlerList(), leave.getHandlers());
        assertNotSame(enter.getHandlers(), leave.getHandlers());

        assertSame(session, enter.getSession());
        assertSame(session, leave.getSession());
        assertEquals(session.playerId(), enter.getPlayerId());
        assertEquals(session.playerId(), leave.getPlayerId());
        assertEquals(session.sessionId(), enter.getSessionId());
        assertEquals(session.sessionId(), leave.getSessionId());
        assertEquals(session.providerId(), enter.getProviderId());
        assertEquals(session.providerId(), leave.getProviderId());
        assertEquals(7L, enter.getRevision());
        assertEquals(10L, leave.getRevision());
        assertEquals(AfkCause.AUTOMATIC, enter.getCause());
        assertEquals(AfkCause.STAFF_REMOVE, leave.getCause());
        assertEquals(AfkCause.AUTOMATIC, leave.getSession().entryCause());
    }
}
