package com.pinnaclesmp.pinnacleafk;

import com.pinnaclesmp.pinnacleafk.AfkSessionState.Cause;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;

/** One instance per enable. Only the server thread can commit a transition. */
final class AfkTransitionController<S extends AfkTransitionController.Bound> {
    interface Bound {
        AfkSessionState session();
    }

    record Change(AfkSessionState session, long revision, Cause cause) {
        boolean entering() {
            return revision == session.entryRevision();
        }
    }

    private final Thread serverThread = Thread.currentThread();
    private final UUID providerId = UUID.randomUUID();
    private final Map<UUID, S> active = new HashMap<>();
    private final Map<UUID, ArrayDeque<Runnable>> pending = new HashMap<>();
    private final Consumer<Change> listener;
    private long revision;
    private boolean draining;

    AfkTransitionController(Consumer<Change> listener) {
        this.listener = listener;
    }

    Map<UUID, S> states() {
        return Collections.unmodifiableMap(active);
    }

    long revision() {
        return revision;
    }

    void drain() {
        checkThread();
        draining = true;
    }

    // The factory builds private state only. No callbacks until the state is committed.
    boolean enter(UUID id, Cause cause, Function<AfkSessionState, S> factory,
                  Consumer<S> establish, Consumer<S> present) {
        checkThread();
        if (draining || active.containsKey(id)) {
            return false;
        }
        AfkSessionState session = new AfkSessionState(providerId, id, UUID.randomUUID(), revision + 1, cause);
        S state = factory.apply(session);
        active.put(id, state);
        Change change = new Change(session, ++revision, cause);
        dispatch(id, () -> establish.accept(state), () -> {
            listener.accept(change);
            if (active.get(id) == state && !draining) {
                present.accept(state);
            }
        });
        return true;
    }

    boolean leave(S expected, Cause cause, Runnable cleanup, Runnable notifyPlayer) {
        checkThread();
        if (expected == null) {
            return false;
        }
        UUID id = expected.session().playerId();
        if (active.get(id) != expected) {
            return false;
        }
        active.remove(id);
        Change change = new Change(expected.session(), ++revision, cause);
        dispatch(id, cleanup, () -> {
            listener.accept(change);
            if (!active.containsKey(id) && !draining) {
                notifyPlayer.run();
            }
        });
        return true;
    }

    // A synchronous listener or entity callback may toggle again. Commit immediately for
    // gameplay checks, but finish the current notification before delivering the next.
    private void dispatch(UUID id, Runnable prepare, Runnable action) {
        ArrayDeque<Runnable> queue = pending.get(id);
        if (queue != null) {
            queue.addLast(action);
            prepare.run();
            return;
        }
        queue = new ArrayDeque<>();
        pending.put(id, queue);
        try {
            queue.addLast(action);
            prepare.run();
            while (!queue.isEmpty()) {
                queue.removeFirst().run();
            }
        } finally {
            pending.remove(id);
        }
    }

    private void checkThread() {
        if (Thread.currentThread() != serverThread) {
            throw new IllegalStateException("AFK transitions require the server thread");
        }
    }
}
