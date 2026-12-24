package com.pinnaclesmp.pinnacleafk;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AfkDisplayRecoveryTest {
    @Test
    void healthyMarkerIsReusedWithoutAttachmentOrSpawn() {
        FakeOperations ops = new FakeOperations();
        Marker existing = new Marker();
        existing.attached = true;

        assertSame(existing, AfkDisplayRecovery.recover(existing, ops));
        assertEquals(0, ops.attaches);
        assertEquals(0, ops.spawns);
        assertEquals(List.of(existing), ops.refreshed);
        assertTrue(ops.removed.isEmpty());
    }

    @Test
    void missingMarkerIsCreatedAndAttached() {
        FakeOperations ops = new FakeOperations();

        Marker recovered = AfkDisplayRecovery.recover(null, ops);

        assertNotNull(recovered);
        assertTrue(recovered.attached);
        assertEquals(1, ops.spawns);
        assertEquals(1, ops.attaches);
        assertEquals(List.of(recovered), ops.refreshed);
        assertTrue(ops.removed.isEmpty());
    }

    @Test
    void detachedMarkerIsReattachedWithoutCreatingDuplicate() {
        FakeOperations ops = new FakeOperations();
        Marker existing = new Marker();

        assertSame(existing, AfkDisplayRecovery.recover(existing, ops));
        assertTrue(existing.attached);
        assertEquals(1, ops.attaches);
        assertEquals(0, ops.spawns);
        assertTrue(ops.removed.isEmpty());
    }

    @Test
    void wrongWorldOrInvalidMarkerIsRemovedBeforeReplacement() {
        FakeOperations ops = new FakeOperations();
        Marker existing = new Marker();
        existing.usable = false;
        ops.mustBeRemovedBeforeSpawn = existing;

        Marker recovered = AfkDisplayRecovery.recover(existing, ops);

        assertNotNull(recovered);
        assertNotSame(existing, recovered);
        assertEquals(List.of(existing), ops.removed);
        assertTrue(existing.removed);
        assertTrue(recovered.attached);
        assertEquals(1, ops.spawns);
    }

    @Test
    void failedReattachmentRemovesOldMarkerAndTriesOnlyOneReplacement() {
        FakeOperations ops = new FakeOperations();
        Marker existing = new Marker();
        existing.attachAllowed = false;
        ops.mustBeRemovedBeforeSpawn = existing;

        Marker recovered = AfkDisplayRecovery.recover(existing, ops);

        assertNotNull(recovered);
        assertTrue(recovered.attached);
        assertEquals(List.of(existing), ops.removed);
        assertEquals(2, ops.attaches);
        assertEquals(1, ops.spawns);
    }

    @Test
    void failedNewAttachmentIsCleanedUpAndCanRecoverOnNextAttempt() {
        FakeOperations ops = new FakeOperations();
        ops.spawnedAttachmentAllowed = false;

        assertNull(AfkDisplayRecovery.recover(null, ops));
        assertEquals(List.of(ops.lastSpawned), ops.removed);
        assertTrue(ops.lastSpawned.removed);
        assertEquals(1, ops.spawns);
        assertEquals(1, ops.attaches);

        ops.spawnedAttachmentAllowed = true;
        Marker recovered = AfkDisplayRecovery.recover(null, ops);
        assertNotNull(recovered);
        assertTrue(recovered.attached);
        assertEquals(2, ops.spawns);
        assertEquals(1, ops.removed.size());
    }

    @Test
    void attachmentResultIsNotTrustedWithoutActualPassengerRelationship() {
        FakeOperations ops = new FakeOperations();
        ops.fakeSuccessfulAttachment = true;

        assertNull(AfkDisplayRecovery.recover(null, ops));
        assertTrue(ops.lastSpawned.removed);
        assertTrue(ops.refreshed.isEmpty());
    }

    @Test
    void stateInvalidationDuringSpawnCleansUpWithoutAttachment() {
        FakeOperations ops = new FakeOperations();
        ops.invalidateOnSpawn = true;

        assertNull(AfkDisplayRecovery.recover(null, ops));
        assertTrue(ops.lastSpawned.removed);
        assertEquals(0, ops.attaches);
        assertTrue(ops.refreshed.isEmpty());
    }

    @Test
    void stateInvalidationDuringReattachmentRemovesMarkerWithoutReplacement() {
        FakeOperations ops = new FakeOperations();
        Marker existing = new Marker();
        ops.invalidateOnAttach = true;

        assertNull(AfkDisplayRecovery.recover(existing, ops));
        assertTrue(existing.removed);
        assertEquals(0, ops.spawns);
        assertTrue(ops.refreshed.isEmpty());
    }

    @Test
    void stateInvalidationDuringNewAttachmentCleansUpReplacement() {
        FakeOperations ops = new FakeOperations();
        ops.invalidateOnAttach = true;

        assertNull(AfkDisplayRecovery.recover(null, ops));
        assertTrue(ops.lastSpawned.removed);
        assertEquals(1, ops.spawns);
        assertTrue(ops.refreshed.isEmpty());
    }

    @Test
    void invalidatedSessionDoesNotSpawn() {
        FakeOperations ops = new FakeOperations();
        ops.current = false;
        assertNull(AfkDisplayRecovery.recover(null, ops));
        assertEquals(0, ops.spawns);
    }

    @Test
    void refreshExceptionStillRemovesCandidate() {
        FakeOperations ops = new FakeOperations();
        ops.throwOnRefresh = true;

        assertThrows(IllegalStateException.class, () -> AfkDisplayRecovery.recover(null, ops));
        assertTrue(ops.lastSpawned.removed);
    }

    private static final class Marker {
        boolean usable = true;
        boolean attached;
        boolean attachAllowed = true;
        boolean removed;
    }

    private static final class FakeOperations implements AfkDisplayRecovery.Operations<Marker> {
        boolean current = true;
        boolean spawnedAttachmentAllowed = true;
        boolean fakeSuccessfulAttachment;
        boolean invalidateOnAttach;
        boolean invalidateOnSpawn;
        boolean throwOnRefresh;
        int spawns;
        int attaches;
        Marker lastSpawned;
        Marker mustBeRemovedBeforeSpawn;
        final List<Marker> removed = new ArrayList<>();
        final List<Marker> refreshed = new ArrayList<>();

        @Override
        public boolean isCurrent() {
            return current;
        }

        @Override
        public boolean isUsable(Marker marker) {
            return marker.usable && !marker.removed;
        }

        @Override
        public boolean isAttached(Marker marker) {
            return marker.attached;
        }

        @Override
        public boolean attach(Marker marker) {
            attaches++;
            if (invalidateOnAttach) {
                current = false;
            }
            marker.attached = marker.attachAllowed && !fakeSuccessfulAttachment;
            return marker.attachAllowed;
        }

        @Override
        public Marker spawn() {
            if (mustBeRemovedBeforeSpawn != null) {
                assertTrue(mustBeRemovedBeforeSpawn.removed,
                        "old marker must be removed before creating a replacement");
            }
            spawns++;
            lastSpawned = new Marker();
            lastSpawned.attachAllowed = spawnedAttachmentAllowed;
            if (invalidateOnSpawn) {
                current = false;
            }
            return lastSpawned;
        }

        @Override
        public void refresh(Marker marker) {
            refreshed.add(marker);
            if (throwOnRefresh) {
                throw new IllegalStateException("test presentation failure");
            }
        }

        @Override
        public void remove(Marker marker) {
            marker.removed = true;
            marker.attached = false;
            removed.add(marker);
        }
    }
}
