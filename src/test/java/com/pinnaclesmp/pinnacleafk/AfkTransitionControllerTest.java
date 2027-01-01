package com.pinnaclesmp.pinnacleafk;

import com.pinnaclesmp.pinnacleafk.AfkSessionState.Cause;
import com.pinnaclesmp.pinnacleafk.AfkTransitionController.Change;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class AfkTransitionControllerTest {
    private record State(AfkSessionState session) implements AfkTransitionController.Bound {}

    private final UUID id = UUID.randomUUID();
    private final List<Change> events = new ArrayList<>();
    private Consumer<Change> observer = change -> {};
    private final AfkTransitionController<State> controller = new AfkTransitionController<>(change -> {
        events.add(change);
        observer.accept(change);
    });

    private State current() {
        return controller.states().get(id);
    }

    private boolean enter(Cause cause) {
        return controller.enter(id, cause, State::new, s -> {}, s -> {});
    }

    private boolean leave(State state, Cause cause) {
        return controller.leave(state, cause, () -> {}, () -> {});
    }

    @Test
    void everyExitKeepsOriginalIdentityAndCommitsExactlyOnce() {
        for (Cause cause : Cause.values()) {
            if (cause == Cause.AUTOMATIC) {
                continue;
            }
            assertTrue(enter(Cause.AUTOMATIC));
            State state = current();
            assertFalse(enter(Cause.MANUAL));
            assertTrue(leave(state, cause));
            assertFalse(leave(state, Cause.RESPAWN));
            assertNull(current());
            Change entry = events.get(events.size() - 2);
            Change exit = events.getLast();
            assertTrue(entry.entering());
            assertFalse(exit.entering());
            assertSame(entry.session(), exit.session());
            assertEquals(Cause.AUTOMATIC, exit.session().entryCause());
            assertEquals(cause, exit.cause());
            assertEquals(entry.revision() + 1, exit.revision());
            assertEquals(events.size(), controller.revision());
        }
    }

    @Test
    void listenersSeeCommittedStateAndPresentationUsesPostListenerBaseline() {
        List<String> trace = new ArrayList<>();
        StringBuilder tab = new StringBuilder("[Founder] Steve");
        observer = change -> {
            if (change.entering()) {
                assertSame(current().session(), change.session());
                trace.add("entry");
                tab.replace(0, tab.length(), "Steve");
            } else {
                assertNull(current());
                trace.add("silent exit");
            }
        };
        controller.enter(id, Cause.MANUAL, State::new,
                s -> trace.add("protected"), s -> trace.add(tab.toString()));
        controller.leave(current(), Cause.QUIT, () -> trace.add("withdraw"), () -> {});
        assertEquals(List.of("protected", "entry", "Steve", "withdraw", "silent exit"), trace);
    }

    @Test
    void nestedReplacementSerializesNotificationsAndSuppressesStaleOutput() {
        List<String> trace = new ArrayList<>();
        observer = change -> {
            trace.add("start" + change.revision());
            if (change.revision() == 1) {
                State old = current();
                controller.leave(old, Cause.STAFF_REMOVE, () -> {}, () -> fail("obsolete exit"));
                assertTrue(enter(Cause.AUTOMATIC));
                assertFalse(leave(old, Cause.CORRECTION_FAILED));
                assertFalse(leave(old, Cause.DISMOUNT_FAILED));
                assertFalse(leave(old, Cause.QUIT));
            }
            trace.add("end" + change.revision());
        };
        controller.enter(id, Cause.MANUAL, State::new, s -> {}, s -> fail("obsolete entry"));
        assertEquals(List.of("start1", "end1", "start2", "end2", "start3", "end3"), trace);
        assertNotEquals(events.getFirst().session().sessionId(), current().session().sessionId());
        assertEquals(3L, controller.revision());
    }

    @Test
    void revisionsAreProviderWideAndShutdownRejectsReentry() {
        enter(Cause.MANUAL);
        UUID other = UUID.randomUUID();
        controller.enter(other, Cause.AUTOMATIC, State::new, s -> {}, s -> {});
        UUID provider = current().session().providerId();
        assertEquals(provider, controller.states().get(other).session().providerId());
        assertEquals(2L, controller.states().get(other).session().entryRevision());
        controller.drain();
        for (State state : List.copyOf(controller.states().values())) {
            controller.leave(state, Cause.PLUGIN_DISABLE, () -> {}, () -> fail("shutdown broadcast"));
        }
        assertFalse(enter(Cause.MANUAL));
        assertTrue(controller.states().isEmpty());
        assertEquals(4L, controller.revision());
        AfkTransitionController<State> next = new AfkTransitionController<>(events::add);
        next.enter(id, Cause.MANUAL, State::new, s -> {}, s -> {});
        assertNotEquals(provider, next.states().get(id).session().providerId());
        assertEquals(1L, next.revision());
    }

    @Test
    void rejectsOffThreadMutationAndDirectWrites() {
        CompletableFuture.runAsync(() ->
                assertThrows(IllegalStateException.class, () -> enter(Cause.MANUAL))).join();
        assertThrows(UnsupportedOperationException.class, () -> controller.states().clear());
        assertEquals(0L, controller.revision());
    }
}
