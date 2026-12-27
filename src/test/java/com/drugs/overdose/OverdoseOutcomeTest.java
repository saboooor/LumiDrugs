package com.drugs.overdose;

import com.drugs.DrugsV2;
import com.drugs.achievements.AchievementManager;
import com.drugs.addiction.AddictionManager;
import com.drugs.drug.DrugEffectProfile;
import com.drugs.tolerance.ToleranceConfigLoader;
import com.drugs.tolerance.ToleranceTracker;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

import static org.mockito.Mockito.*;

class OverdoseOutcomeTest {
    @TempDir Path folder;
    private final Player player = mock(Player.class);
    private final UUID id = UUID.randomUUID();
    private final AtomicBoolean dead = new AtomicBoolean();

    private void load(String settings) throws IOException {
        Files.writeString(folder.resolve("config.yml"), "overdose:\n" + settings.indent(2));
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getLogger).thenReturn(Logger.getAnonymousLogger());
            OverdoseEffectManager.load(folder.toFile());
        }
    }

    @AfterEach void reset() throws IOException {
        ToleranceTracker.resetAllTolerance(player);
        OverdoseEffectManager.resetOverdoseCounts(player);
        load("settings: {}");
    }

    @Test void firstAttemptCanEarnOnlyOneOutcomeWithTheRealCounter() throws IOException {
        when(player.getUniqueId()).thenReturn(id);
        when(player.getName()).thenReturn("Alex");
        when(player.isDead()).thenAnswer(call -> dead.get());
        doAnswer(call -> { dead.set(true); return null; }).when(player).setHealth(0);
        try (var config = mockStatic(ToleranceConfigLoader.class);
             var achievements = mockStatic(AchievementManager.class);
             var plugin = mockStatic(DrugsV2.class)) {
            achievements.when(AchievementManager::createContext).thenCallRealMethod();
            config.when(() -> ToleranceConfigLoader.getMaxTolerance("coffee")).thenReturn(1);
            ToleranceTracker.onDrugUse(player, "coffee");
            load("""
                    settings: {threshold: 1}
                    default:
                      effects: [{type: death}]
                    """);
            OverdoseTracker.handleOveruse(player, "coffee");
            achievements.verify(() -> AchievementManager.processTrigger(
                    eq(player), eq("overdose_death"), anyMap()));
            achievements.verify(() -> AchievementManager.processTrigger(
                    eq(player), eq("overdose_survive"), anyMap()), never());
        }
    }

    @Test void sharedAttemptsGrantOneOutcomePerDoseAcrossDrugs() throws IOException {
        load("""
                settings: {threshold: 2, track-per-drug: false}
                default:
                  effects: [{type: death}]
                """);
        when(player.getUniqueId()).thenReturn(id);
        when(player.isDead()).thenAnswer(call -> dead.get());
        doAnswer(call -> { dead.set(true); return null; }).when(player).setHealth(0);
        try (var config = mockStatic(ToleranceConfigLoader.class);
             var achievements = mockStatic(AchievementManager.class)) {
            config.when(() -> ToleranceConfigLoader.getMaxTolerance(anyString())).thenReturn(1);
            achievements.when(AchievementManager::createContext).thenCallRealMethod();
            ToleranceTracker.onDrugUse(player, "coffee");
            ToleranceTracker.onDrugUse(player, "vape");

            OverdoseTracker.handleOveruse(player, "coffee");
            OverdoseTracker.handleOveruse(player, "vape");

            achievements.verify(() -> AchievementManager.processTrigger(
                    player, "overdose_survive", Map.of("drug_id", "coffee", "attempt", 1)));
            achievements.verify(() -> AchievementManager.processTrigger(
                    player, "overdose_death", Map.of("drug_id", "vape")));
            achievements.verifyNoMoreInteractions();
            verify(player).setHealth(0);
        }
    }

    @Test void configuredDeathHappensOnceAndPreservesLaterMessages() throws IOException {
        load("""
                settings: {threshold: 1}
                default:
                  effects: [{type: death}, {type: message, text: later}, {type: death}]
                """);
        useAtCap(1, true);
        verify(player).setHealth(0);
        verify(player).sendMessage("later");
        verify(player, never()).sendMessage(contains("too tolerant"));
    }

    @Test void disabledOverdosesDoNotRecordAnAttemptOrAwardSurvival() throws IOException {
        when(player.getUniqueId()).thenReturn(id);
        load("settings: {enabled: false}");
        try (var config = mockStatic(ToleranceConfigLoader.class);
             var achievements = mockStatic(AchievementManager.class)) {
            config.when(() -> ToleranceConfigLoader.getMaxTolerance("coffee")).thenReturn(1);
            ToleranceTracker.onDrugUse(player, "coffee");
            OverdoseTracker.handleOveruse(player, "coffee");
            org.junit.jupiter.api.Assertions.assertEquals(0, ToleranceTracker.getOverdoseAttempts(player, "coffee"));
            achievements.verifyNoInteractions();
        }
    }

    @Test void lethalDamageAlsoCountsWithoutAnotherHealthWrite() throws IOException {
        load("""
                settings: {threshold: 1}
                default:
                  effects: [{type: damage, amount: 10}]
                """);
        doAnswer(invocation -> { dead.set(true); return null; }).when(player).damage(10.0);
        useAtCap(1, true);
        verify(player, never()).setHealth(anyDouble());
    }

    @Test void warningUsesConfiguredThresholdAboveThree() throws IOException {
        load("settings: {threshold: 5}");
        useAtCap(4, false);
        verify(player).sendMessage(contains("too tolerant"));
    }

    @Test void nonfatalEffectAtLowerThresholdDoesNotAlsoShowThePreThresholdMessage() throws IOException {
        load("""
                settings: {threshold: 1}
                default:
                  effects: [{type: message, text: survived}]
                """);
        useAtCap(1, false);
        verify(player).sendMessage("survived");
        verify(player, never()).sendMessage(contains("too tolerant"));
    }

    private void useAtCap(int attempt, boolean fatal) {
        when(player.getUniqueId()).thenReturn(id);
        when(player.getName()).thenReturn("Alex");
        when(player.getLocation()).thenReturn(new Location(null, 0, 64, 0));
        when(player.isDead()).thenAnswer(invocation -> dead.get());
        doAnswer(invocation -> { dead.set(true); return null; }).when(player).setHealth(0);
        try (var tolerance = mockStatic(ToleranceTracker.class);
             var config = mockStatic(ToleranceConfigLoader.class);
             var addiction = mockStatic(AddictionManager.class);
             var warnings = mockStatic(OverdoseWarnings.class);
             var achievements = mockStatic(AchievementManager.class);
             var plugin = mockStatic(DrugsV2.class);
             var items = mockConstruction(ItemStack.class)) {
            config.when(() -> ToleranceConfigLoader.getMaxTolerance("coffee")).thenReturn(8);
            tolerance.when(() -> ToleranceTracker.getToleranceLevel(player, "coffee")).thenReturn(8);
            tolerance.when(() -> ToleranceTracker.isAtMaxTolerance(id, "coffee")).thenReturn(true);
            tolerance.when(() -> ToleranceTracker.incrementOverdoseCount(player, "coffee")).thenReturn(attempt);
            var profile = new DrugEffectProfile("coffee", List.of(), Material.SUGAR, "Coffee", List.of());
            profile.applyEffects(player, null);
            // A second profile on the same laced item must not process another fatal dose.
            if (fatal) profile.applyEffects(player, null);
            tolerance.verify(() -> ToleranceTracker.incrementOverdoseCount(player, "coffee"));
            addiction.verify(() -> AddictionManager.onDrugUse(player, "coffee"));
            achievements.verify(() -> AchievementManager.processTrigger(
                    player, "overdose_death", Map.of("drug_id", "coffee")), fatal ? times(1) : never());
            achievements.verify(() -> AchievementManager.processTrigger(
                    player, "overdose_survive", Map.of("drug_id", "coffee", "attempt", attempt)), fatal ? never() : times(1));
        }
    }
}
