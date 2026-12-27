package com.drugs.overdose;

import com.drugs.DrugsV2;
import com.drugs.commands.DrugsCommand;
import com.drugs.tolerance.ToleranceTracker;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OverdoseAttemptsTest {
    @TempDir Path folder;
    private final Player player = player();

    private static Player player() {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getName()).thenReturn("Alex");
        return player;
    }

    private void load(String settings) throws IOException {
        Files.writeString(folder.resolve("config.yml"), "overdose:\n" + settings.indent(2));
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getLogger).thenReturn(Logger.getAnonymousLogger());
            OverdoseEffectManager.load(folder.toFile());
        }
    }

    @AfterEach void cleanup() throws IOException {
        ToleranceTracker.resetAllTolerance(player);
        OverdoseEffectManager.resetOverdoseCounts(player);
        load("settings: {}");
    }

    @Test void adminResetClearsEveryAttemptButKeepsToleranceAndOtherPlayers() throws IOException {
        load("settings: {track-per-drug: true}");
        Player other = player();
        ToleranceTracker.onDrugUse(player, "joint");
        ToleranceTracker.incrementOverdoseCount(player, "joint");
        ToleranceTracker.incrementOverdoseCount(player, "vape");
        ToleranceTracker.incrementOverdoseCount(other, "joint");
        CommandSender admin = mock(CommandSender.class);
        when(admin.hasPermission("drugs.admin.overdose")).thenReturn(true);
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getPlayer("Alex")).thenReturn(player);
            new DrugsCommand().onCommand(admin, null, "drugs", new String[]{"overdose", "reset", "Alex"});
        }
        assertEquals(0, ToleranceTracker.getOverdoseAttempts(player, "joint"));
        assertEquals(0, ToleranceTracker.getOverdoseAttempts(player, "vape"));
        assertEquals(1, ToleranceTracker.getToleranceLevel(player, "joint"));
        assertEquals(1, ToleranceTracker.getOverdoseAttempts(other, "joint"));
        assertEquals(1, ToleranceTracker.incrementOverdoseCount(player, "joint"));
        ToleranceTracker.resetAllTolerance(other);
    }

    @Test void globalAttemptsCombineDrugsAndSurviveUnrelatedNormalUse() throws IOException {
        load("settings: {track-per-drug: false, threshold: 2}");
        assertEquals(1, ToleranceTracker.incrementOverdoseCount(player, "joint"));
        ToleranceTracker.onDrugUse(player, "edible");
        assertEquals(2, ToleranceTracker.incrementOverdoseCount(player, "vape"));
        assertEquals(2, ToleranceTracker.getOverdoseAttempts(player, "joint"));
        assertEquals(2, ToleranceTracker.getOverdoseAttempts(player, "vape"));
        load("settings: {track-per-drug: false, threshold: 4}");
        assertEquals(2, ToleranceTracker.getOverdoseAttempts(player, "vape"));
        load("settings: {track-per-drug: true}");
        assertEquals(0, ToleranceTracker.getOverdoseAttempts(player, "vape"));
        assertEquals(1, ToleranceTracker.incrementOverdoseCount(player, "joint"));
        assertEquals(1, ToleranceTracker.incrementOverdoseCount(player, "vape"));
    }

    @Test void expiryUsesMinutesFromTheLastAttemptWithoutExtendingOnRead() throws IOException {
        load("settings: {attempt-expiry: 1}");
        UUID id = player.getUniqueId();
        assertEquals(1, OverdoseAttempts.increment(id, "JOINT", 10_000));
        assertEquals(2, OverdoseAttempts.increment(id, "joint", 69_999));
        assertEquals(2, OverdoseAttempts.count(id, "joint", 129_998));
        assertEquals(0, OverdoseAttempts.count(id, "joint", 129_999));
        assertTrue(OverdoseAttempts.trackedDrugs(id, 129_999).isEmpty());
        assertEquals(1, OverdoseAttempts.increment(id, "joint", 130_000));
        assertEquals(1, OverdoseAttempts.increment(id, "joint", 190_000));
        load("settings: {attempt-expiry: 0}");
        assertEquals(2, OverdoseAttempts.increment(id, "joint", 1_000_000_000L));
    }

    @Test void disabledAttemptsCannotCarryAcrossReload() throws IOException {
        load("settings: {enabled: false}");
        assertEquals(0, ToleranceTracker.incrementOverdoseCount(player, "joint"));
        load("settings: {enabled: true}");
        assertEquals(1, ToleranceTracker.incrementOverdoseCount(player, "joint"));
    }

    @Test void globalStagesAreSharedButDrugSpecificEffectsStillTakePrecedence() throws IOException {
        load("""
                settings: {threshold: 1, track-per-drug: false}
                drug_specific:
                  vape:
                    effects: [{type: message, text: specific}]
                staged:
                  enabled: true
                  first:
                    effects: [{type: message, text: first}]
                  second:
                    effects: [{type: message, text: second}]
                """);
        try (var plugin = mockStatic(DrugsV2.class)) {
            for (String id : new String[]{"vape", "joint", "edible"}) {
                int count = ToleranceTracker.incrementOverdoseCount(player, id);
                OverdoseEffectManager.processOverdose(player, id, count);
            }
            var order = inOrder(player);
            order.verify(player).sendMessage("specific");
            order.verify(player).sendMessage("first");
            order.verify(player).sendMessage("second");
        }
    }

    @Test void warningsBelowTheThresholdDoNotSkipTheFirstTwoStages() throws IOException {
        load("""
                settings: {threshold: 3}
                staged:
                  enabled: true
                  first:
                    effects: [{type: message, text: first}]
                  second:
                    effects: [{type: message, text: second}]
                  third:
                    effects: [{type: message, text: third}]
                """);
        try (var plugin = mockStatic(DrugsV2.class)) {
            for (int attempt = 1; attempt <= 5; attempt++) {
                OverdoseEffectManager.processOverdose(player, "joint", attempt);
            }
            var order = inOrder(player);
            order.verify(player).sendMessage("first");
            order.verify(player).sendMessage("second");
            order.verify(player).sendMessage("third");
            OverdoseEffectManager.resetOverdoseCounts(player);
            OverdoseEffectManager.processOverdose(player, "joint", 3);
            order.verify(player).sendMessage("first");
        }
    }
}
