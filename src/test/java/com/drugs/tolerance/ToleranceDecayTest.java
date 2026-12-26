package com.drugs.tolerance;

import com.drugs.achievements.AchievementManager;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class ToleranceDecayTest {
    @Test void resetClearsCleanSlateProgressBeforeTheNextDose() {
        var player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        try (var config = mockStatic(ToleranceConfigLoader.class);
             var achievements = mockStatic(AchievementManager.class)) {
            config.when(() -> ToleranceConfigLoader.getMaxTolerance("first")).thenReturn(2);
            config.when(() -> ToleranceConfigLoader.getDecayMinutes("first")).thenReturn(0);
            achievements.when(AchievementManager::createContext).thenCallRealMethod();
            ToleranceTracker.onDrugUse(player, "first");
            ToleranceTracker.onDrugUse(player, "first");
            ToleranceTracker.resetAllTolerance(player);
            ToleranceTracker.onDrugUse(player, "first");
            ToleranceTracker.processDecay(player);
            assertEquals(0, ToleranceTracker.getToleranceLevel(player, "first"));
            achievements.verify(() -> AchievementManager.processTrigger(player, "decay_full",
                    Map.of("drug_id", "first")), never());
        } finally {
            ToleranceTracker.resetAllTolerance(player);
        }
    }

    @Test void failedAchievementDoesNotLeaveDecayedToleranceInTheCache() {
        var player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        try (var config = mockStatic(ToleranceConfigLoader.class);
             var achievements = mockStatic(AchievementManager.class)) {
            config.when(() -> ToleranceConfigLoader.getMaxTolerance("first")).thenReturn(1);
            config.when(() -> ToleranceConfigLoader.getDecayMinutes("first")).thenReturn(0);
            achievements.when(AchievementManager::createContext).thenCallRealMethod();
            achievements.when(() -> AchievementManager.processTrigger(player, "decay_full",
                    Map.of("drug_id", "first"))).thenThrow(new IllegalStateException("trigger failed"));
            ToleranceTracker.onDrugUse(player, "first");
            assertThrows(IllegalStateException.class, () -> ToleranceTracker.processDecay(player));
            ToleranceTracker.processDecay(player);
            assertEquals(0, ToleranceTracker.getToleranceLevel(player, "first"));
        } finally {
            ToleranceTracker.resetAllTolerance(player);
        }
    }

    @Test void aPassDecaysOnlyDueEntriesAndGrantsCleanSlateOnce() {
        var player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        try (var config = mockStatic(ToleranceConfigLoader.class);
             var achievements = mockStatic(AchievementManager.class)) {
            config.when(() -> ToleranceConfigLoader.getMaxTolerance("first")).thenReturn(1);
            config.when(() -> ToleranceConfigLoader.getMaxTolerance("second")).thenReturn(5);
            config.when(() -> ToleranceConfigLoader.getDecayMinutes("first")).thenReturn(0);
            config.when(() -> ToleranceConfigLoader.getDecayMinutes("second")).thenReturn(10);
            achievements.when(AchievementManager::createContext).thenCallRealMethod();
            ToleranceTracker.onDrugUse(player, "first");
            ToleranceTracker.onDrugUse(player, "second");
            assertEquals(1, ToleranceTracker.getToleranceLevel(player, "first"));
            ToleranceTracker.processDecay(player);
            ToleranceTracker.processDecay(player);
            assertEquals(0, ToleranceTracker.getToleranceLevel(player, "first"));
            assertEquals(1, ToleranceTracker.getToleranceLevel(player, "second"));
            achievements.verify(() -> AchievementManager.processTrigger(player, "decay_full",
                    Map.of("drug_id", "first")), times(1));
        } finally {
            ToleranceTracker.resetAllTolerance(player);
        }
    }
}
