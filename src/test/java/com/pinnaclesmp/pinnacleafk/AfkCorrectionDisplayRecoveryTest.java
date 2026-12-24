package com.pinnaclesmp.pinnacleafk;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class AfkCorrectionDisplayRecoveryTest {
    private static final Path PLUGIN_SOURCE = Path.of(
            "src/main/java/com/pinnaclesmp/pinnacleafk/PinnacleAfkPlugin.java"
    );

    @Test
    void successfulCorrectionRefreshesMarkerBeforeReturningSuccess() throws IOException {
        String source = Files.readString(PLUGIN_SOURCE);

        int bindingCheck = source.indexOf("if (!AfkStateBinding.mayContinueAfterCorrection(");
        int markerRefresh = source.indexOf("refreshAfkDisplay(player, state);", bindingCheck);
        int successReturn = source.indexOf("return true;", markerRefresh);

        assertTrue(bindingCheck >= 0, "correction must retain its exact-state success guard");
        assertTrue(markerRefresh > bindingCheck, "a successful correction must restore the AFK marker");
        assertTrue(successReturn > markerRefresh, "marker recovery must happen before correction reports success");
    }

    @Test
    void newAndRecoveredMarkersSharePositioning() throws IOException {
        String source = Files.readString(PLUGIN_SOURCE);

        int createStart = source.indexOf("private TextDisplay createAfkDisplay(Player player)");
        int createEnd = source.indexOf("private void positionAfkDisplay(TextDisplay display)", createStart);
        String createMethod = source.substring(createStart, createEnd);
        assertTrue(createMethod.contains("positionAfkDisplay(spawnedDisplay);"),
                "new markers, including replacements, must use the corrected height");

        int refreshStart = source.indexOf("private void refreshAfkDisplay(Player player, AfkState state)");
        int refreshEnd = source.indexOf("private void removeAfkDisplay(AfkState state)", refreshStart);
        String refreshMethod = source.substring(refreshStart, refreshEnd);
        assertTrue(refreshMethod.contains("AfkDisplayRecovery.recover(existing,"),
                "existing or replacement markers must pass the common recovery checks");
        assertTrue(refreshMethod.contains("positionAfkDisplay(textDisplay);"),
                "reused or reattached markers must have their height restored");
    }

    @Test
    void periodicReconciliationRecoversMarkersEvenWithoutCorrection() throws IOException {
        String source = Files.readString(PLUGIN_SOURCE);
        int start = source.indexOf("private void reconcileAfkState()");
        int end = source.indexOf("private boolean enforceAfkLock(", start);
        String reconcileMethod = source.substring(start, end);

        assertTrue(reconcileMethod.contains("settings.nametagIndicatorEnabled()"));
        assertTrue(reconcileMethod.contains("AfkTiming.isDue(now, state.nextDisplayCheckNanos)"),
                "marker health checks must be scheduled rather than running every tick");
        assertTrue(reconcileMethod.contains("refreshAfkDisplay(player, state);"),
                "stationary players must get recovery without a correction teleport");
    }

    @Test
    void recoveryRequiresSameWorldValidMarkerAndLiveSession() throws IOException {
        String source = Files.readString(PLUGIN_SOURCE);
        int start = source.indexOf("private void refreshAfkDisplay(Player player, AfkState state)");
        int end = source.indexOf("private void removeAfkDisplay(AfkState state)", start);
        String refreshMethod = source.substring(start, end);

        assertTrue(refreshMethod.contains("textDisplay.isValid()"));
        assertTrue(refreshMethod.contains("textDisplay.getWorld().equals(player.getWorld())"));
        assertTrue(refreshMethod.contains("return player.addPassenger(marker);"));
        assertTrue(refreshMethod.contains("return player.getPassengers().contains(marker);"));
        assertTrue(refreshMethod.contains("return isCurrentAfkState(playerId, state)"));
        assertTrue(refreshMethod.contains("AfkTiming.isDue(now, state.nextDisplayRetryNanos)"),
                "failed marker attachments must not be retried every correction tick");
        assertTrue(refreshMethod.contains("state.displayRecoveryInProgress"),
                "synchronous spawn or mount events must not nest recovery for the same session");
    }

    @Test
    void cleanupClearsTrackedIdAndRetryDeadlines() throws IOException {
        String source = Files.readString(PLUGIN_SOURCE);
        int start = source.indexOf("private void removeAfkDisplay(AfkState state)");
        int end = source.indexOf("private boolean loadAndValidateConfig()", start);
        String removeMethod = source.substring(start, end);

        assertTrue(removeMethod.indexOf("state.afkDisplayEntityId = null;")
                < removeMethod.indexOf("display.remove();"),
                "clear ownership before entity removal can trigger events");
        assertTrue(removeMethod.contains("state.nextDisplayCheckNanos = AfkTiming.NO_DEADLINE;"));
        assertTrue(removeMethod.contains("state.nextDisplayRetryNanos = AfkTiming.NO_DEADLINE;"));
        assertTrue(removeMethod.contains("display.remove();"));
    }
}
