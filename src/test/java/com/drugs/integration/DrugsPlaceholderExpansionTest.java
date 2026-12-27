package com.drugs.integration;

import com.drugs.drug.DrugRegistry;
import com.drugs.tolerance.ToleranceConfigLoader;
import com.drugs.tolerance.ToleranceTracker;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DrugsPlaceholderExpansionTest {
    private final DrugsPlaceholderExpansion expansion = new DrugsPlaceholderExpansion(null);

    @Test void effectivenessKeepsTheWholeIdAndUsesStableDecimalFormatting() {
        var player = mock(Player.class);
        when(player.isOnline()).thenReturn(true);
        when(player.getPlayer()).thenReturn(player);
        Locale before = Locale.getDefault();
        try (var registry = mockStatic(DrugRegistry.class);
             var tolerance = mockStatic(ToleranceTracker.class);
             var config = mockStatic(ToleranceConfigLoader.class)) {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            registry.when(() -> DrugRegistry.isDrugRegistered("energy_drink")).thenReturn(true);
            tolerance.when(() -> ToleranceTracker.getToleranceLevel(player, "energy_drink")).thenReturn(2);
            config.when(() -> ToleranceConfigLoader.getMaxTolerance("energy_drink")).thenReturn(6);
            config.when(() -> ToleranceConfigLoader.getEffectivenessMultiplier("energy_drink", 2)).thenReturn(0.725);
            assertEquals("72.5", expansion.onRequest(player, "energy_drink_effectiveness"));
            assertEquals("72.5", expansion.onRequest(player, "ENERGY_DRINK_EFFECTIVENESS"));
            assertEquals("6", expansion.onRequest(player, "ENERGY_DRINK_MAX"));
            assertEquals("2", expansion.onRequest(player, "ENERGY_DRINK"));
            assertNull(expansion.onRequest(player, "missing_effectiveness"));
        } finally {
            Locale.setDefault(before);
        }
    }

    @Test void exactRegisteredNamesWinOverSuffixes() {
        var player = mock(Player.class);
        when(player.isOnline()).thenReturn(true);
        when(player.getPlayer()).thenReturn(player);
        try (var registry = mockStatic(DrugRegistry.class); var tolerance = mockStatic(ToleranceTracker.class)) {
            registry.when(() -> DrugRegistry.isDrugRegistered("test_max")).thenReturn(true);
            tolerance.when(() -> ToleranceTracker.getToleranceLevel(player, "test_max")).thenReturn(4);
            assertEquals("4", expansion.onRequest(player, "test_max"));
        }
    }

    @Test void unavailablePlayersHaveEmptyValues() {
        var offline = mock(OfflinePlayer.class);
        assertEquals("", expansion.onRequest(null, "coffee"));
        assertEquals("", expansion.onRequest(offline, "coffee"));
        when(offline.isOnline()).thenReturn(true);
        assertEquals("", expansion.onRequest(offline, "coffee"));
    }
}
